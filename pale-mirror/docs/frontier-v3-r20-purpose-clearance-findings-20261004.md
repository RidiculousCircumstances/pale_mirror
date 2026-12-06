# R20 purpose and delivered-clearance correction

## Observed facts and static causes

On source62e533d8, R20/Clearwater at revision273795/t185689 had209 bread,
10 nourished and11 starving residents. Farmer7-13 had eaten and its harvest
job4, plus jobs5/6, had confirmed delivery; the field was GROWING. The previous
service-egress correction therefore made real progress, but did not close food
throughput. Residents7-2/7-20 retained MOVE meals while their HOT presentation
goals were PATROL; others retained GUARD. Native ambient dispatch enters meal
navigation only for MEAL, and activity capability refuses foreign-purpose motion.

`ResidentActivityProcess.reduceMealStarted` retargets only an already-HOT lease.
`AmbientBodyConfirmationProcess` and restart-to-HOT transition restore the
historical goal without consulting the now-retained activity. A meal that exists
by admission/recovery can consequently retain EAT while its physical executor
keeps PATROL/GUARD. Correct current source selection in `goalFor` alone does not
repair this admission boundary. Fix: orchestration reselects purpose at the exact
HOT-admission/recovery event instant, through the existing exclusive coordinator.
Body confirmation remains custody evidence, not an activity selector or pose writer.

Baker7-9's DELIVERED job remained active with a rejected return-to-workshop
route. Later diagnostics showed canonical body97,64,10 and indexed physical
body134,65,12. The DELIVERED COLD planning branch checked an open scene but not
ambient/common physical custody, unlike ordinary movement. It could thus write
COLD pose after presentation closed while the physical body remained owned.
The branch also required workshop return to finalize already-delivered bread,
and the scene candidate filter excluded every DELIVERED job. These are connected
source contradictions, not a claim that every native path failure shares one cause.

Fix: delivery retains only depot-access clearance. The registered scene can
reopen for an inside delivered worker; independent common inspection confirms
exit, then the scene drains. Finalization changes job/execution ownership, never
pose. COLD clearance excludes all retained physical authority. The clearance
target derives from the typed depot port and shared surveyed ground, not natural
Y, a bakery coordinate or a workshop-return cursor. Later travel is activity-owned.

## Verification and limits

One focused regression covers stale prepared and restart lease goals with a
retained meal, preserving resource claim, phase, actor position and lease revision.
The connected bakery test checks physical-custody exclusion after scene close,
snapshot recovery, exact inside-scene re-admission, witnessed exit and pose-free
finalization. Existing meal/activity and HOT/COLD bakery checks cover food effects
and exact output accounting. An obsolete ambient-release fixture was updated to
perform common inspection before release; release cannot fabricate pose/health.

This correction does not claim full UAE acceptance or fix measured server TPS.
Same-world deployment must save/stop normally and validate recovery; no force-clear,
canonical edit or world reset is part of this task. Runtime receipts/results are
recorded in CONTINUITY and the clean detached release's deployment receipt.

Checkpoint1fbcb11b is deployed in the same R20 after vanilla save/stop. Focused
verification passed33 distinct functional checks by composition, architecture
checks, native/pilot/test compile, guardrails and detached packaged-JAR validation.
Actual ordinary PMTestPilot joined Clearwater on the matching lean pack at
140.5,68,-1.5, then settled by gravity. Affected leases recovered as HOT MEAL,
not PATROL, and moved to waiting points. At t205042 four additional residents
had completed eating (10->14 nourished;11->7 starving), bread263->258. Old
baker7-9 DELIVERED job completed normally. No fresh quarantine/conflicts.
Player is left connected for the requested follow-up. These bounded observations
do not claim complete food throughput, a new harvest cycle, full UAE or M3.
