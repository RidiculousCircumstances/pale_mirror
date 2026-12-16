# Current REST timing and legacy routine retirement

Test-only source02a18e9a9 after delivered game5c1f52f45. The per-method map is
[current-rest-map.tsv](current-rest-map.tsv):19 still-open baseline methods,
13MERGE/4DELETE/2MOVE-REWRITE. T2119 death was already transferred and is not
counted again. All11baseline SeatedLeisure,7Routine and3Codec methods now have
current decisions;Codec retains its one useful pure wire test.

The single distinct transfer extends ResidentBehaviourLifecycleTest through real
current reducers/events/codecs: prepare exact ENTER, confirm seated, PAUSING,
recover, retain reservation through pauseTicks-1, transition at exact pauseTicks
to EXITING while authority remains, prepare/confirm exact EXIT, then release
activity once. Recovered cooldown refuses a valid next offer at eligibleAt-1 and
admits it exactly at eligibleAt. Existing tests separately retain delayed
admission/preparation windows, displacement, pending MEAL handoff, saved-body
exit, authored purpose and native permission/death/unload. No full geographic
REST/food E2E or player visualization claim.

Old aggregate validation required global routine/execution publication together;
current independent owners intentionally tolerate delayed peer publication.
Healing belongs to Clinical with its own body acknowledgement, not a leisure
execution/schedule. Specific global resident IDs, actorMovements and ambient
clock decorators are not separate current owners. Household meal ownership and
conservation remain current; HumanPopulation does not regain authority.

Before deleting both old suites, the only external helper caller GuardDutyTest
was changed from ResidentRoutineProcessTest.apply to existing ModelEventDriver.
Both implementations apply registered reducers inside unpublished transition,
skip ScheduleEffect, then validate transition; event/cause labels differ only in
test bookkeeping. GuardDuty's remaining old scenarios were not run or declared
passing from this compile-only helper replacement.

Transitive test infrastructure closure: remove private northwatch-routines and
northwatch-leisure profile registrations/providers/ruleset aliases, exclusive
NorthwatchLeisureFixture and four dependent disposable-northwatch JSON scenarios.
Catalog is testFixtures-only and explicitly cannot be discovered or linked by a
production server/mod. The deleted fixture mutates absent aggregate actors and
work/population state, not independent owners. NorthwatchDining's true/routine
variant loses its sole caller; remove boolean/forwarding overload and retain its
separately registered dining variant pending later review. No former profile
kept behind a new name or archive; no world/data/backups changed. Immutable
production r36/r37 content and actual Native ResidentRoutines.selectKind /
authoredSeats / ResidentRoutine.Kind stay; those have real current consumers.
Other old routine process/capability/catalog APIs still have static consumers;
this slice does not falsely label them orphaned. Remaining T6 closure stays open.

Removed7files:2old JUnit suites/1fixture/4JSON;19original method bodies removed
including2Codec methods. Exact scoped diff53added/2005deleted,net1952lines:
707test Java +41fixture Java +10profileproperties +1194scenario JSON.

Verification:26JUnit executions PASS/0failed/0skipped30s (Lifecycle12,
Deadline1,Authored2,Codec1,architecture10). Initial normal pause version26PASS29s;
final version includes actual cooldown refusal/acceptance, no changed timer.
All main/pilot/test consumers compile PASS4s after removal;Node scenario tests
63PASS0failed/0skipped362ms, including current declaration/profile validation.
No source reference to removed helpers/profile IDs remains. New Java lines stay
within existing style width;diffcheckPASS. Actual native contact6 prior evidence
reused because production unchanged. Evidence owningbuild/test-cleanup-20261215/
t5-current-rest-pause-cooldown-results,t5-retired-rest-consumer-compile.log,
t5-retired-rest-scenario-validation.log. No additional game deployment warranted
for test/fixture/tool declarations; delivered game5c1f52f45 remains stopped6117.

Progress:85of103fully-failing dispositions complete;18classes/3763original rows
remainPENDING. Full main suite has not been run. Next movement/body/courtesy group
is being mapped;repair-worker yield/disease and broad T8/T9 remain open.
