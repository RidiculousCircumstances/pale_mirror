# Architecture audit execution — final snapshot, 15 December 2026

The original59 engineering cards and471 classified findings now have current
explicit dispositions at clean implementation `8b25aeb67feb0a3bd21bac4dd4a3285c91f738cd`.
Four previously additional cards OPS-01/TEST-05/TEST-06/TEST-07 and new DEL-03 are
also recorded. This closes execution/disposition of the original audit program,
with the concrete limitations below. It does not certify a green full test suite,
physical gameplay, performance, or absence of all possible architectural debt.

Original `matrix.tsv`, `queue.tsv`, `overlap.tsv` and audit metrics remain unchanged.
The new [471-finding table](final-findings.tsv), [59-card table](final-tasks.tsv),
[metrics](final-metrics.tsv) and [final orphan decisions](final-orphan-dispositions.tsv)
are the execution result. Per-card checks, decisions, risks and Git refs remain in
[progress.tsv](progress.tsv) and the linked wave reports. Final tables describe
this identified revision; they are not mutable replacements for the historical audit.

## Architectural result

Removed unused interfaces/legacy admission branches, old courier single-trip input,
unused callbacks, presentation adapters, diagnostic values and test-only production
policies. Pure reference helpers used only by tests were moved to their actual test
source set; the historical simulator itself remained supported at this snapshot.
A subsequent explicit user decision now retires Reference/SourceGraybox in the next
T1–T10 program; the earlier retention decisions are superseded by that new scope.
No historical simulator was removed or renamed into another module in this series.

Consolidated exact route material/damage predicates, decontamination policy,
recipe support in ProductionCatalog, repair identity, heat-transfer constraints,
trade publication qualification, food-capacity/wake comparisons, production remainder
facts, body matching, navigation request construction, stock release, operation
acknowledgement, retirement status mapping, rail shape conversion and shared geometry.
Resource custody, exact equipment identity, native receipts, interruption/recovery and
owner-specific refusal semantics remain at their authoritative owners. No parallel
poller, compatibility store or new timer was introduced to compensate for ownership.

Research also rejected unjustified consolidation. Typed equipment observations,
short stock/tool retirement loops, body read-order adapters and immutable cultivation
input type edges remain separate for concrete identity/read-order/ownership reasons.
Seven original INVESTIGATE clone groups still exist deliberately; the table records
why a helper/interface would cost more or change semantics.82 remaining exact AST
clone groups are not82 newly discovered defects.35 original SCC witnesses remain
accepted boundaries; task-related SCC/focus decisions link to actual changed owners.

DEL-01 is delivered. ECO-01/02 now use aligned immutable full plans/admission,
known station/recipe/batch identity before existing-work exemptions, and wake the
existing economic lane on publication. Historical crash attribution is unavailable,
not a reason to retain an unguarded current path. ECO-03: retained plan2173 allowed
wheat3/bread1 and was consumed consistently; the full historical solver-input/query
join is absent. Controlled equal-input models chose bread32/OPTIMAL both with and
without a bread>=2 bound. Later retained plan1007 wheat254/bread89 is historical
supporting evidence, not a fresh runtime result or explanation of plan2173.

## Final orphan fixed point

After stage8,15 further unused top-level types were found and removed: old aggregate
snapshot/projector DTOs, Reference directive/objective enums, scene labels, infection
cell value, melee advice cache, continuation/visibility/pickup/status/town-hall/queue
helpers and explicit unused SavedData wrapper. See the per-type table. No live world,
serialized file or wire ID was removed. The unused Graybox StructuralInput memo,
ThreadLocal structural-derivation guard, unused overlay composition and redundant
whole-object maps were removed. Actual object geometry, readability hive overlay,
physical-loss mask and cocoon compilation remain. Domain assertions now read canonical
state; obsolete projector/cache/budget/queue tests were removed with their mechanisms.

Fresh source/pilot/resource/tool reference checks and79 recursive installed addonJARs
support absence of consumers. Snapshot and removed public memo APIs had a separate
constant-pool check. A scan to fixed point found0 additional newly zero-main-reference
files within the same main-artifact scope. Registered Visuals subscribers/Mixins/GameTests
were explicitly retained; their omission from the hosted main JAR was not treated as
proof that they were dead.58 removed/moved stage8+final types are absent across23 JARs
in the paired artifact tree. This count is distinct from all cumulative deletions.

## Comparable measurements

Unchanged original Scan.java/audit.py were copied into ignored build diagnostics and
run against final tracked source and checksum-matching installed main artifact.
No old pinned run.sh or original metrics output was overwritten. Source-set line
counts include comments/blank lines. Bytecode classes include nested/anonymous classes;
Visuals source is counted in main files/LOC but its separate artifact is excluded from
the hosted-main bytecode dependency graph, consistently with the baseline.

| Metric | Original152fdf38e | Final8b25aeb67 | Change |
|---|---:|---:|---:|
| Production Java files | 4522 | 4440 | -82 |
| Production Java lines | 415490 | 410340 | -5150 |
| Hosted-main bytecode classes | 9513 | 9351 | -162 |
| AST branch score | 105185 | 104064 | -1121 |
| Exact AST clone groups | 96 | 82 | -14 |
| Declarations in duplicate groups | 251 | 219 | -32 |
| Private no-direct-methodref candidates | 110 | 77 | -33 |
| Bytecode-derived source dependency edges | 58536 | 57833 | -703 |
| Largest SCC files | 1856 | 1859 | +3 |
| Second SCC files | 422 | 424 | +2 |
| Third SCC files | 217 | 217 | +0 |
| Condensation DAG maximum depth | 23 | 23 | +0 |

Largest SCCs grew slightly; this program did not break apart the core world/model
component. No claim of broad decoupling or measured speedup follows from line removal.
Private candidate reduction110→77 comprises30 exact original method descriptors
removed and3 existing NBT codec methods now called by real encode/decode paths.
The remaining77 are registered Mixins, not evidence of77 dead private methods.

Cumulative Git diff uses --no-renames, including source moves and real additions:

| Source set | Lines removed | Added | Net fewer lines | Files deleted | Added | Net fewer files |
|---|---:|---:|---:|---:|---:|---:|
| main | 6348 | 1198 | 5150 | 89 | 7 | 82 |
| test | 3491 | 1534 | 1957 | 24 | 8 | 16 |
| testFixtures | 0 | 10 | -10 | 0 | 1 | -1 |

All Java:7097 net fewer lines and97 net fewer files.89 main files deleted and7
added gives82 fewer production files; some deletions are renames/source-set moves,
so89 is not a count of removed mechanisms. Bytecode class count falls by162,
including nested/anonymous classes and source-set moves. Final increment alone:
28 files changed,15 lines added/1230 deleted,net−1215,15 top-level types removed.

## Verification and delivery

Stage8 retained477PASS/1configured journalSKIP across deduplicated valid selected
slices, not a full suite. Final selected batch:101PASS/16FAIL (domain34PASS,
frontier58PASS/16FAIL,Neo9PASS). Fifteen Readability and one HiveMobilization failure
were compared with HEAD versions of the changed compiler/test:31 comparable cases,
exactly the same16 failures/messages and0 differences. Old tests assume active
HumanPopulation/Hive or a route maintenance board that current authored bootstrap
does not create. These failures are visible, not disabled or redefined as success.
The read-only adviser independently confirmed the absent scout/conditional board
premises and retained compiler semantics. Remaining broad fixture cleanup is now
explicitly authorized by the subsequent test-depth T1–T10 assignment.

Main/test/testFixtures/pilot consumers compile in the selected build graph.
Main and Visuals JAR verification and actual architecture-debt ratchet PASS.
The prior35→23 active debt inventory was preserved; no ceiling raised. Existing
root guardrails still fail on250-column/large-file limits; no cosmetic owner splits
were made to hide these.19 ratchet unit/negative checks from stage8 remain valid.
Rust is unavailable; the unchanged verified native kernel was reused, SHA256
c3b8d3d1bde78133bdd7d05a80cd06c626f82ecaaa004df302b4157205995928.
No fresh Rust build, full graphical/product acceptance or performance result claimed.

Pack index183 files, preflight, publication, checksum-pinned shared installer and
fresh deployment verification PASS. An initial installer URL used the installed
rather than hosted basename and returned404; corrected to the published-current URL,
then installation/hash verification completed. No server was started with a missing
or mismatched main artifact. Visuals bytes unchanged. Normal joint clean resume from
80ddd8548; same geographic world/database, no reset, rollback or migration.

Source `8b25aeb67feb0a3bd21bac4dd4a3285c91f738cd`. Main SHA256 `46c52a9c7c6dbca49a572f6690e9c1074a0ab0e9f9b1be61adeba1ba08385e1f`; SHA512 `943e791861e6c783f203ad02641dbc4a810143b3b7edcf8cb3422d62af7417c4ecb97e176bf4fc700912cf362a71dfceb2c98daf8e4f64e286f53e65029aa955`.

Visuals SHA256 `8df635cc2734364ce18bde2c2a12aec0d5f6df2a01676393847bf8ad5a351dc6`. Runtime `/home/rd/far-frontier-server`, unit `far-frontier-v3-live.service`, wrapper PID3111804, actual Java PID3111830 (Java22 executable/CWD verified), fresh start epoch1797358946, port25565.

World `natural-causal-handoff-seed140-20261214`, database `pm_main_causal_handoff_20261214`, namespace `3b6f6706-4880-47a0-be14-44ab30f5b3d1`, process `297d6cbd-dce6-4c0e-b21e-0505eaa1af67`. At tick74088:REGISTERED,330residents recovered/0failed,12security owners recovered/0failed,0source/body conflicts. COLD scope/nativeBodies0; this proves recovery, not physical gameplay or sustained economic throughput.

## Concrete residuals and next program

OPS-01 remains a host-wide memory capacity risk: previous global OOM was not
established as a mod leak. Mitigation is stopped server during heavy checks/index,
single Gradle worker, bounded heap and20GiB service cap. Unrelated host processes
are outside this task's ownership; safe permanent capacity isolation requires host
resource allocation, not a gameplay timer or unrelated service termination. At final
receipt host available12GiB, project free133GiB; no newOOM in this series.

The existing root style/size guardrail failures and legacy fixture failures remain
explicit, not acceptance claims. They do not require restoring retired composition.
No engine/client/performance issue was invented from a source count. The broad test
inventory was previously outside retrospective rewrite scope; user has now explicitly
authorized it, including complete Reference/SourceGraybox retirement. That new work
will maintain a separate execution ledger, preserve original audits and cover all
5020 baseline methods plus subsequent changes, not merely known red tests.

No push, SSH source modification, world/user-data/backup deletion or unrelated
service change. Implementation tracked clean; pack tracked clean at3628f01 with
untracked .f0v-baseline preserved. Governance unrelated protocol/material-flow WIP
and original untracked audit/depth packages are preserved. No task test/client/capture
process remains; live test server remains running after verified delivery.

Raw local receipts are under implementation `build/architecture-audit/`:
final-{artifacts,delivery-receipt,source-metrics,metrics}.json,
final-baseline-comparison/comparison.json, final-cleanup-checks.log,
final-package.log, final-{preflight,publish,install,start,deployment-verify}.log,
and reinventory/{tools,metrics}. These support the concise canonical tables above.
