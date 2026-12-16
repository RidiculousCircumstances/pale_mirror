# Current household starvation condition

Source e03be4dc0 repairs a confirmed source/contract gap: native households kept
nutrition but did not own the required separate bounded starvation condition.
The old global ResidentStarvationProcess was not a current implementation.
SettlementActivityState.Person now stores ResidentStarvation with nutrition;
withMeal/withProduction preserve it and all genesis/fixtures state NONE explicitly.
No reset overload, new actor/store/timer or population scan is introduced.

SettlementMealReview integrates from the OLD nutrition interval before changing
satiety. All four interval-closing branches (semantic threshold, meal admission,
confirmed COLD and CLOSED/APPLIED native consumption) persist condition and
nutrition in the same exact-person Changed. Preparation/APPLIED without CLOSED
keeps the old interval and condition. Food does not instantly cure severity.
Current authority/body life facts gate integration; undated death freezes the last
accepted condition, rather than making notification time the death instant.
Applied resource receipts still close. No damage/work/speed/death consequence.
Existing diagnostics show stored/effective severity and fractional remainders
read-only from the retained interval. No new endpoint or unsupported outcome.

Local household schema12 stores condition in events and snapshots and rejects11.
The old snapshot lacks reconstructible condition history: no silent NONE or
invented past severity. A fresh disposable native world/DB/runtime is used for
this incompatible schema; original runtime/world/DB,paired images and artifacts
remain untouched. This is a new test run,not continuation of its prior progress.
Canonical architecture and resident-life contract updated to current owner.
Independent read-only reviewer found no substantive implementation gap and
confirmed that seated dining/production yield remain separate open work.

107scoped executions PASS0SKIP:81Frontier (including architecture10)+26NeoForge.
Frontier phase31s;NeoForge/guards14s. CompileTest/Pilot and3guardsPASS.
New threshold/fed-recovery tests protect exact event/snapshot/stale/repeated
predecessor and unchanged stock/work/vitality. Existing native/COLD receipt and
late-death tests now retain nonzero severity/exposure, preserving exact debit/
closure/idempotence assertions. Real PostgreSQL integration runs actual
PersistentSettlementActivity,queues stop during its pending persist,starts a new
ActorSystem with the same persistence identity and rejects the old input after
replay. This is actual database replay,not a codec-only substitute; snapshot
encoding is separately covered. Peers receive no mutations for idle threshold.

Two legacy global-process methods MOVE/MERGE after these replacement checks.
New current methods:2owner regressions+1actual PG replay. NetJava+107LOC;
product correction and useful regression coverage,not a line-count exercise.
Initial31s run had2failures from an overly broad assertion insertion into
unrelated fixtures;corrected setup/assertion scope. Initial new journal fixture
had2compile errors (shared OwnerStop and required ResourceStockSources),corrected
against actual API. No production validation weakened. Raw t5-owned-starvation-*
logs and final-results XML retain failures and successful exact scopes.

Clean paired JARs PASS;23recursiveJARs0/859actual retired types,Rust unchanged.
Source e03be4dc00fddfdade5ada1ada093e064afd1676/tree7c568ca941be3cef726119684ea7539508435031.
MainSHA2564de4da73cefd007db961ac71c41f6b586dde66fe5bac2e77c0c17a368cbe3de2.
Fresh runtime /home/rd/proj/pale-mirror-work/test-cleanup-runtime-20261216;
world test-cleanup-owner-life-seed140-20261216;
DB pm_test_cleanup_owner_life_20261216,sameexistingPostgreSQLcontainer.
Only SQL schema2527bytes copied,no old rows/world data. Installed through pack
preflight/publish/install. First Java launch failed before VM creation because
copied GC option referenced absent logs/;created directory and started bootstrap
again at1797396536. First partial preparation stopped on a directory marker
copied as file;finished only verified empty-DB/static inputs,no DB/world deletion.
Native generation9060columns and geographic/fabric validation completed;fresh
330/330+12/12REGISTERED,0failed/conflicted,namespace7543e850-358c-46ca-80bb-2f0e16fe422a.
InitialJava2500963/processafc5141e-6a72-4ebe-9dc7-1f51bff1183e saved5849,
pending0/all dimensions/JVMexit. Hook captured initial joint world/DB pair
stop-1797396909-c5ae9ff1 in test-cleanup-owner-life-checkpoints-20261216.
Ordinary --resume-clean then recovered same world/namespace with actualJava2549792,
process ec4675a9-20aa-417e-acc9-57fa1d5e89f0;fresh330+12REGISTERED,0failed/conflicted,
status6569. Actor diagnostic before/after restart exposes actual stored/effective
condition (both0 at this short early interval),retained nutrition and remainders.
Native stop saved6576/surveys4/pending0,all dimensions saved,actual JVM/ports exit.
Pair manifest/restore identity verified;no actual DB/world restore executed.
Original b5f8 runtime and12450world/DB remain untouched. Pack validatePASS/clean.
New known-existing startup players diagnostic still throws world namespace not
ready before stamp;explicitly queued T9,not hidden as a clean-log claim. Generic
mod/client-only mixin warnings also persist. This is startup/recovery/save proof,
not native starvation-at-zero or full gameplay acceptance. Nonzero condition
persistence is proved by actual household PG regression. Fullmainrun NOT run.
