# Pale Mirror execution protocol

Status: binding, revision 2026-09-24-EVIDENCE-FIRST. This replaces the prior
[protocol](archive/engineering-agent-protocol_2026-09-22_pre_simplification.md).
Product contracts, safety, actual authority and acceptance requirements are
unchanged. Historical instructions are evidence, not additional workflow rules.

## Assignment and autonomy

The user's current assignment, recorded in CONTINUITY.md, determines roles.
Currently main is the sole executor: code, tests, diagnosis, technical review,
documentation and result. Only the scoped advisory `progress-reviewer` below is
permitted; no implementation workers or further delegation. No skill or old work order may restore
a PM-only prohibition, require Terra or introduce an intermediate permission gate.

If the user later explicitly restores paired work, the executor owns technical
design and the delivered result; PM owns product priorities, contracts and
conformance review. PM does not micromanage methods or duplicate diagnosis.
Only in that paired mode: check executor liveness after ten minutes of silence,
never more frequently; inspect its exact process handle/status, not intermediate
implementation. A healthy check needs no message. Silence is not failure.
Do not spawn or resume an agent merely because paired-mode rules exist.

Ordinary scoped refactoring, debugging, tests, harness repairs and justified
retries need no repeated approval. Escalate actual scope/contract/authority
changes, safety risks or evidenced impasses, not each failed command.
A work order states outcome, invariants, known contradiction, authority and
acceptance. It does not prescribe every file, algorithm, run or report.

## Scoped progress review (accepted 2026-11-14)

The user approved one advisory reviewer, GPT-6.1-Sol with high reasoning.
Its sole profile and prompt are in
[`../.codex/agents/progress-reviewer.toml`](../.codex/agents/progress-reviewer.toml).
The local `~/.codex/agents/progress-reviewer.toml` symlink makes that same file
discoverable across this project's checkouts; do not keep a second prompt copy
or change the global config/model to configure this role. Its remit is Pale Mirror.

Use judgment at a substantive point: before a complex slice after its source map
exists, when progress appears stuck or scope is drifting, or when evaluating a
slice's completion. None is a mandatory review on every slice/edit or a new gate.
First assess the signal yourself: compare the remaining uncertainty, actual
connected behavior and failure cause with what previous actions changed. Repeated
unchanged failures, rereading without a new question, unconnected infrastructure,
adjacent scope growth or inability to explain the next action's information gain
may warrant help. Elapsed time or attempt count alone does not establish a stall;
a long investigation resolving relevant unknowns is progress. If the executor can
explain and correct the direction directly, no review is required.

Start the reviewer with a fresh context (`fork_turns="none"`), model
`gpt-6.1-sol`, reasoning `high`. Provide the original outcome and boundaries,
one concrete review question/trigger, actual implementation/path/diff references,
relevant evidence and its limits, remaining uncertainty and proposed next action.
Pass source facts rather than a persuasive account. Reuse existing artifacts;
do not build a parallel review ledger, reporting system or mandatory packet file.
The reviewer may read relevant sources and use Codebase Memory/Serena for questions
they answer; these are not ritual tool calls or proof of complete reference coverage.

If the current spawn surface cannot select a named custom-agent profile, read
the canonical TOML and put its complete `developer_instructions` in the launch
message together with that packet; explicitly set the same model/reasoning and
fresh context. Do not assume that `task_name` selects a profile, silently use the
parent model, or add another orchestration framework. Native custom-agent loading
and an explicit prompt launch are alternative bindings to the same canonical role.

The reviewer inspects only: no edits, memory/index writes, builds/tests, native
runs, server operations or subagents. Parent permissions/MCP are inherited; the
behavioral restriction does not create a read-only sandbox. Read-only source and
evidence commands are allowed. It advises and does not acquire approval authority.
Required corrections need a supported reachable defect, observed violation or
unfulfilled original requirement. Preferences/speculation are not blockers; real
acceptance and safety requirements remain binding. Additional checks need a named
uncertainty and a decision they can change. "No substantive findings" is valid.

Return the conclusion, supported findings or their absence, material unknowns,
the next useful action and unnecessary work to stop, in proportion to the question.
Main reasons about the advice and remains responsible for the result. Do not
automatically implement every suggestion or dismiss a proved defect. A correction
does not trigger another review by itself; re-review only for a new material
uncertainty. No review-until-clean loop, numerical quotas, timer or recurring agent.
Completion follows the original contract and sufficient evidence, not zero comments.

## Context and communication

Canonical governance lives in /home/rd/proj/pm-governance/pale-mirror.
At session entry or loss of retained context, read its AGENTS.md and compact
CONTINUITY.md. Consult the active order and relevant contracts when scope,
authority or an affected invariant needs clarification; reopening unchanged
documents is not a prerequisite to resuming a well-defined repair. During uninterrupted
work reuse already-read unchanged instructions. Check a small diff/hash when
external changes are plausible; do not reload all files on each goal continuation.
Project-local skill routes are optional reference navigation, not topic-triggered
prerequisites. Read a selected skill fully, respecting host-required skills;
reuse unchanged retained context. Read only task-relevant linked references. Archived ledgers,
inactive orders and former operating models are not bootstrap dependencies.

Keep CONTINUITY.md current, concise (roughly 1000 words, maximum 1000 lines),
and factual. Archive historical detail with links, preserving authority,
contradictions, receipt identity and cumulative blocker cost. Do not keep a
second active ledger in a source checkout. Exact headings, risk-label reports,
separate execution checklists and duplicate plan synchronization are not required.
Keep enough durable context to resume safely, without making documentation a
prerequisite for an ordinary scoped repair.

Work in coherent blocks through implementation and relevant verification.
Communicate material progress/blockers concisely; do not end a goal turn merely
to restate a plan, restart context reading or produce ceremonial status tables.
Do not claim background monitoring when no live mechanism exists.

## Accepted tactical fork for checkpoint migration (2026-11-14)

The user selected a separate fork with one target resident architecture. This
replaces continuing the mixed old/new implementation in place. The functional
scope and gameplay stages below remain; their implementation moves to the fork.
The concrete transition and goal amendment live in
[the checkpoint plan](frontier-v3-checkpoint-recovery-transition.md#принятый-подход-отдельный-форк).

Preserve the current branch, histories, WIP and evidence as the reference version.
Create the fork as a source branch/worktree under `/home/rd/proj/pale-mirror-work/`;
do not migrate either repository or fork pack/governance authority. Preserve and
identify unrelated work separately. Develop the fork only; no parallel feature
maintenance or continuous merging with the reference version is required.

Reuse the implemented Typed owners, canonical Persistence/PostgreSQL, Drools,
CPU scheduler, joint checkpoint tools and verified native execution. Remove old
resident execution/recovery infrastructure and old/new dispatch branches from
the fork. An unported feature is unavailable there, never routed to an old
executor or canonical store. Keep reusable gameplay algorithms and immutable
content; remove their dependency on replaced infrastructure as each slice is
connected. Preserve the explicitly deferred hive behind its existing boundary;
do not spread its legacy machinery through the new resident core.

Build one connected slice, verify its relevant behavior and joint recovery,
then add the next slice using the same target architecture. Do not reconstruct
old crash guarantees or tests solely to reproduce the former implementation.
Keep existing useful evidence at its stated scope; the assembled fork still
needs integration evidence. A temporary reduction of available features is
accepted during development; the full non-hive goal and final fresh-world
server delivery are unchanged. Prefer static transfer analysis and substantive
edge checks; no new test framework, second ledger or per-handler game campaign.

The sole continuity ledger records the current activation state and actual
implementation checkout; do not infer that the fork already exists from this
accepted method.

## Accepted persistent-owner migration sequence (2026-11-12, scope retained)

The user selected option 2: a bounded ordinary-server host migration followed
by small complete gameplay slices. Apply that sequence inside the accepted fork,
without mixed resident executors. The full goal remains all reachable non-hive
families and required kernel/host boundaries. Hive behaviour is preserved;
its migration and scheduler replacement remain deferred.

Stage A is ordinary startup and recovery. Its exit result is: a new world
starts through the independent persistent owners, creates a resident through
the real admission path, performs an actual physical action, stops the server
process, recovers the same world with the same artifact, and continues without
a duplicate body or effect. An ActorSystem restart inside a GameTest JVM is
component evidence and cannot discharge this stage. Scope is the required
startup/shutdown, explicit owner addresses, PostgreSQL recovery, existing
CpuServiceScheduler, one native executor, native-save coordination and the
boundary preserving hive behaviour. Reuse existing verified components.
Add common machinery only for an identified obstacle to this exit result;
do not expand other families while ordinary startup remains unconnected.

Stage B is gameplay adoption of security. Start with an explicitly prepared,
assigned and armed guard as test input: ordinary player assault, pursuit,
visible strike, combat termination and return to the retained task. Then adopt
equipment acquisition/return and economically caused appointment. The complete
security chain, interruption, ownership handoff and recovery remain mandatory.
Prepared conditions never substitute for production economic decisions or
fabricate a terminal outcome.

Stage C adopts connected production/supply, transport, agriculture, meals,
care, leisure and other reachable non-hive families. Stage D proves joint
HOT/COLD/combat, relevant failures/recovery and 20 settlements x5 residents with
CPU, ready-age/queues, persistence, GC and RAM evidence, fixes failures and
publishes a verified clean-ref build to the main server in a NEW world.
These stages describe order, not permission to shrink the goal or postpone
relevant failure/performance checks until the end.

Each gameplay slice names one concrete server result, traces its affected real
call graph and writers before editing, makes a coherent change and selects
relevant checks. Its integrated acceptance uses the server scenario; individual
diagnostic/edit iterations need not launch it. An early native probe may precede
a completed implementation when it answers a concrete unresolved question.
A failed scenario determines the next discriminator/repair; do not escape it by
beginning a neighbouring family.
Before implementing a connected slice, establish its source-level transfer map:
current and intended state owners, command/event producers and consumers,
continuations after route/I/O waits, native application and recovery boundaries,
and the replaced writers/calls to remove. Identify engine-dependent unknowns
separately. Implement the connected changes together, then select focused checks
and an integrated game run by the remaining uncertainty. Reuse that map instead
of rediscovering each neighbouring handler during implementation. This requires
an actionable understanding, not a new mandatory document or exhaustive design
of unrelated families; an early native discriminator remains valid.
Record the newly active path, the replaced writer removed and the conditions
still unverified in the sole continuity ledger. No new card, audit form or
per-edit test campaign is required. A transferred fact has one canonical
owner and store: no actor-to-legacy-WAL copy or competing old executor.

At least every ten minutes of active work, report done/verified work, the
current stage of the full goal, current work, decisions and reasons, obstacles
and the next concrete result. Explain progress since the previous report,
the evidence and impact of blockers, and the next action to resolve them.
Include remaining estimates for both the nearest milestone and the full goal,
with units, basis and uncertainty; explain revisions. If a time estimate has
no defensible basis, state that explicitly, report the concrete remaining work
and identify what evidence will enable a better estimate. No invented human-day
conversion or completion percentage. Preserve the last report time in CONTINUITY.md.
A stage is complete only when its stated actual-server result is evidenced;
component tests, code volume and handler counts cannot establish it.

## Focused simulation scenarios (accepted 2026-11-13)

Separate preparation, readiness, the intervention and its domain outcome. Choose
one question and the least expensive real composition capable of answering it.
Use prepared inputs through existing owners/player actions for focused checks;
retain separate end-to-end evidence that economics produces those inputs.
Fixtures and diagnostics remain read-only and never fabricate the tested outcome.
Do not replay settlement establishment for each narrow physics/recovery correction.

Before an intervention, observe its actual prerequisites: current role, exact
body/execution, resources and relevant reach/visibility/geometry. Select a subject
by the declared semantic conditions, then bind its exact identity once. Ambiguous
or truncated selection must fail visibly; never silently substitute a new subject
or operation after evidence begins. Follow the admitted operation rather than an
incidental attempt number unless that number is an explicit verified premise.
Wait for conditions/events with finite hang bounds, not arbitrary sleeps.

Report whether preparation failed, the tested invariant failed, or evidence is
missing, preserving actual observations. Preparation failure is a product failure
when preparation itself is under test. Do not automatically dismiss it as harness
noise. Keep real persistence-plugin/database recovery checks below Minecraft;
reserve native scenarios for engine-dependent behavior and a few complete economic
stories. Broad autonomous/scale runs check invariants under variation, without
assuming a particular eligible resident or incidental event ordering. Reuse the
existing setup runner, pilot, persistence test tools and evidence paths; no second
framework or mandatory per-edit test campaign is introduced.

## Verification cost: static analysis first (2026-11-14)

Prefer source analysis over execution for questions it can settle. Establish the
real affected path and remaining uncertainty, make the connected correction, then
choose the least expensive faithful verification. This does not prescribe a fixed
number of launches, a time quota, a new form or additional user approvals.

A run is justified by new information that can change the implementation,
diagnosis or an actual acceptance claim. Examples include unresolved engine
behavior, a materially changed boundary, a recorded failure requiring a focused
discriminator, or a due integration/release obligation. Routine reassurance,
private checkpoints, small edits and context loss are not such reasons. Reuse
source understanding and evidence whose relevant dependencies are unchanged. A
changed checkout hash alone does not justify repeating an unaffected check. Avoid duplicating the
same assertion across multiple test layers without a distinct failure risk.

After a failure, diagnose its actual cause before choosing the next action. Prefer
fixing all evidenced connected defects together to a repeated edit/relaunch cycle.
A further run is appropriate when it resolves a remaining question; escalating the
number of tests is not itself progress. Do not create tests or tooling merely to
validate already adequate testing machinery.

Local native checks use the existing prepared-input facilities. Do not repeat
settlement establishment, economic appointment or supply to prepare every local
inventory or physics check. Verify those economic transitions separately when
they are the subject of acceptance. A new world is still required for changed
code/profile; the new-world rule does not mandate a complete economic replay.

These rules reduce redundant work, not product guarantees. Keep substantive
negative/recovery coverage and required final gates, report unresolved evidence
honestly, and explain an unusually expensive check by the risk it addresses.
Record only material decisions/results in the existing ledger; no per-run report
or numerical budget ledger is introduced.

## Evidence gate and working-result priority

These are binding decision rules, not a new form, approval gate or reporting
ceremony. Apply them while choosing and implementing work:

1. A problem is actionable when it is observed in the actual product path,
   demonstrated by a reachable source-level counterexample (precondition,
   transition, wrong result), or is an explicit unmet contract/acceptance
   obligation. A synthetic fixture or plausible failure story alone is not
   evidence of a product defect. Label an unverified possibility as a risk,
   never as an established finding or completed diagnosis.
2. Static analysis of real production callers, authority, transition and
   successor state is the default way to find contradictions. A concrete
   source-level counterexample is sufficient to begin a fix; reproducing it
   first in a client is not required. For an unobserved hypothesis whose
   reachable failure cannot be shown in source, investigate only enough to
   discriminate it, then defer it if unsubstantiated. Do not implement a
   remedy for that hypothesis; continue diagnosing any separately observed
   product failure.
3. Before expanding a fix, identify the affected active path and exact
   terminal player-visible or contract result it must restore. Do not build a
   defensive subsystem, scanner, journal, registry or test harness solely for
   a conceivable failure. An irreversible-state hazard may justify a minimal
   guard only when a concrete reachable sequence or explicit contract duty
   establishes it; this rule never permits knowingly unsafe publication or
   waiver of required negative/recovery behavior.
4. Prefer one wired production vertical reaching its terminal/successor result
   to several inactive foundations. Every helper or test facility needs an
   immediate named production consumer or a specific unresolved discriminator.
   If an increment ends with an unused helper, the next increment must connect
   it, establish why it is required, or stop expanding it and resume a
   demonstrated blocker. Preserve WIP; this is not destructive-cleanup authority.
5. A test must be able to change a diagnosis, implementation decision or
   acceptance claim. Use the smallest faithful focused regression for changed
   logic. Use a native/client probe early only if it discriminates a question
   that source analysis cannot settle; use it later when a claim requires real
   physical or player observation. Synthetic negative tests prove their modeled
   case, not the product. Do not recursively validate test infrastructure,
   repeat unchanged matrices or add broad campaigns for reassurance without a
   concrete method failure or decision it would resolve. Rerun when a relevant
   correction or material unanswered risk makes it useful.
   Do not retain an exploratory test merely because it passes. Before adding a
   permanent test, name the reachable defect or contract invariant, the
   production boundary it exercises, and the decision its failure would change.
   If the fixture omits the live condition under investigation, discard that
   experiment after reading its result rather than treating a green baseline as
   regression coverage. Prefer extending an existing focused test to growing
   a separate test suite for every diagnostic hypothesis.
   Audit an existing failing test by the same standard. Separate a product
   contradiction from invalid setup, obsolete contract, fixture interference
   and an over-specified assertion. A fulfilled semantic arrival must not fail
   merely because it took fewer samples than an assumed minimum. Native fixture
   coordinates, declared world bounds and canonical body authority must agree;
   do not weaken production validation to admit an impossible fixture. Retiring
   a test requires naming the removed obligation or its valid replacement,
   not merely a slow/red result. Unclassified failures remain open; changing
   gate selection does not turn a failed release gate green. Prefer a focused
   repaired case before another full aggregate, and record unrelated debt
   explicitly instead of silently widening the current feature.
   When an implementation path is retired, remove tests of its private
   mechanics rather than maintaining a test-only execution path or restoring
   obsolete production APIs. Establish retirement from real callers, not the
   test name or a red result. Preserve live semantic invariants and recovery/
   negative coverage through the current owner; adapt a useful existing test
   to that owner when needed. Record what became obsolete and what coverage
   remains. Compiling the retained test inventory and focused affected checks
   suffice for test sanitation; this alone is not native/product acceptance.
   Native GameTestServer advances ticks without wall-clock pacing. For an
   asynchronous disk or external boundary, advance the test from its actual
   observed readiness, not an assumed callback number or immediate return.
   Keep a finite real no-progress watchdog, started after batch construction
   yields, and an outer finite test bound; GameTest tick count alone is not an
   I/O deadline. Do not block the server thread or force synchronous persistence
   merely to restore a retired fixture assumption. Supply ordinary local demand
   before admission when the production boundary requires observation.
   All fixture block writes and body positions must fit the actual decoded
   template envelope, not a size assumed from its name.
6. At each coherent increment, ask what now works through the active call graph
   that did not before. If only tools, tests, receipts or inactive APIs advanced,
   report plainly that no product result was delivered. Do not start another
   such increment until its consumer is connected or a demonstrated blocker is
   re-prioritized. A theoretical risk must not displace a reproducible player
   failure merely because it admits more tests.
7. Keep evidence labels distinct: observed/reproduced, source-proven,
   contract-required and hypothetical. Passing a unit test proves its modeled
   case only. Close a player-visible fix after its active production path and
   relevant negative/recovery behavior are checked with evidence appropriate
   to the claim. This is a finite acceptance decision, not an indefinite proof
   campaign.

## Test strategy and maintenance

Standing user decision (2026-11-12): integration-first gameplay verification,
risk-based selection, targeted stateful/property checks for ownership and
recovery, and cheap focused checks where they are sufficient. These complement
one another; no fixed pyramid ratios, coverage quotas or test-count targets.
Subsequent user decision (2026-11-12): preserve the existing test inventory as
it is. Apply this strategy to new checks; do not proactively rewrite, merge or
delete existing cases without a further user instruction. The maintenance
guidance below is not authorization for a retrospective suite cleanup.

- Prioritize a complete ordinary chain through the changed production entry
  point and its real collaborators. Check its terminal/successor behaviour early;
  do not postpone integration until every helper has its own test. Use a real
  Minecraft server, database or process restart when that boundary is the risk;
  a pure calculation does not require the whole server.
- Add a permanent test for a concrete reachable failure or required invariant,
  with an observable expected result and distinct value beyond existing checks.
  Choose the cheapest environment that can detect it. For a bug fix, establish
  that the regression check detects the original defect before the correction
  (or on the same bounded check with the correction removed). Do not add tests
  for trivial delegation or unchanged behaviour merely because a file changed.
  A concise test name/comment or ordinary change explanation suffices; no new
  form, registry or approval step is required.
- Assert the contract, not internal call order, private structure or incidental
  iteration counts. Expected results/properties must not simply be calculated
  by repeating the production algorithm under test. Static architecture checks
  should inspect actual dependencies where possible; source-text presence is
  not evidence that the named behaviour executes.
- Arrange prerequisites explicitly, then let production own scheduling, wake
  delivery, admission and execution. A test that manually supplies a wake or
  skips ScheduleEffect checks only that local boundary, not automatic progress.
  Manual aiStep loops likewise do not establish ordinary tick timing or shared
  traffic behaviour. Keep component evidence labelled at its actual scope.
- Cover safety and progress: reject foreign/stale/duplicate effects, and verify
  that an eligible operation advances when its required dependencies succeed.
  Use the process's semantic progress/deadline contract and finite hang bounds;
  eventual completion after an arbitrary huge loop is not latency evidence.
  Performance claims require measured relevant cost/delay under contention.
- Use generated action sequences/properties when event ordering creates the
  risk (retry, cancellation, handoff, duplicate acknowledgement, interruption,
  restart). Prefer maintained tooling, retain reproducible failures and shrink
  them when supported. A reference model must be independent of the algorithm
  being checked; simulated behaviour does not prove native I/O or physics.
- Maintain tests as code: merge overlapping cases with no distinct diagnostic
  value, share stable setup where that improves clarity, and remove checks of
  retired mechanics. A weak test protecting a live unique risk needs repair or
  replacement, not blind deletion. Retain relevant negative/recovery coverage;
  neither a red test nor an assumed deletion percentage proves redundancy.

### Choosing checks and game runs

Standing user decision (2026-11-13): apply the following as engineering guides,
not a rigid sequence or launch cadence. No separate checklist, justification
form, permission or per-run report is introduced. Existing product, safety and
claim-specific acceptance requirements remain binding.

1. Choose checks by the remaining uncertainty. Source inspection, compilation,
   focused tests and Minecraft runs answer different questions. Prefer the least
   costly method that provides sufficient evidence for the risk being checked;
   a cheaper method that cannot observe the boundary is insufficient.
2. Probe uncertain Minecraft behaviour early. A short native experiment can
   precede the complete chain when the design depends on collision, seating,
   chunk loading, damage or another unresolved engine behaviour. Do not postpone
   useful feedback merely to finish the whole implementation first.
3. Combine related checks while shared setup and coherent changes make diagnosis
   easier. Split flows when an early failure hides independent risks, setup is
   too costly or the combined result is ambiguous. A complete gameplay result
   remains the integration target, not a prerequisite to every useful check.
4. Rerun when the run can provide new information. A relevant correction,
   additional tracing, controlled input change or a meaningful check of suspected
   intermittency can justify a repeat before the root cause is known. Avoid
   blind repetitions that neither discriminate a hypothesis nor reduce risk.
5. Match scope to actual impact. Local changes can use narrow checks; shared
   ownership, persistence, movement or delivery changes may require several
   dependent chains. Widen when material dependencies are uncertain, rather than
   assuming a small diff implies a small risk or rerunning everything by default.
6. Reuse prior evidence while its relevant dependencies, inputs and environment
   remain valid. Recheck when a material assumption changes; an unrelated edit
   alone does not invalidate a result. Keep reused evidence at its actual scope.
7. Prepare game runs in proportion to their cost. Before a long run, check
   cheaply available prerequisites such as required mods, configuration, target
   reachability and deadlines consistent with distances, speed and waiting phases.
   Preparation must not become another heavyweight campaign or a demand to prove
   all runtime behaviour statically before observing it.
8. Judge efficiency by time to a verified correction, escaped/recurrent defects
   and diagnostic value/cost. Fewer launches alone are not success. Review wasted
   setup and repeated evidence when useful, without adding quotas, a mandatory
   measurement framework or a new reporting ceremony.

## Diagnosis and verification economy

Standing user principle (2026-11-22): **map the problem before fixing it**.
Before choosing a repair, reconstruct the affected end-to-end process from
current implementation and available evidence. Identify the intended observable
result; actual entry points, owners and dependencies; admission and transition
conditions; required resources and their custody; each wait, its producer and
wakeup; effects, interruption/recovery and terminal or successor state. Check
that neighbouring conditions are mutually reachable and that a completed step
actually enables the next one. For a recurring process, include renewal, capacity,
consumption and feedback: one successful iteration does not establish sustained
operation. Existing tests describe evidence to assess, not authority to preserve
an obsolete restriction.

Scope the map to the causal process and shared boundaries needed for the claimed
result, not the whole repository. Preserve a concise usable account in existing
task notes or the continuity ledger when needed for continued work; no mandatory
new artifact, diagram, template or approval gate. Reuse an unchanged map, state
material unknowns explicitly, and use a targeted runtime probe when it can resolve
them. Mapping precedes the fix, not all diagnostic observation; it requires an
actionable causal model, not certainty about every possible fault. Repair the
source-proven connected contradictions coherently, then verify both the changed
boundary and the intended process result at their appropriate scope. Do not use
successive local fixes or tests to discover predictable adjacent conditions that
were available to source inspection.

Start from the strongest observed contradiction and trace the relevant owner,
transition, custody and terminal/successor path. Choose the next source audit,
focused regression, instrumentation or native check by information gain and cost.
No fixed technique is mandatory first. A method incapable of observing the
current subject is not product evidence; fix the method without permission churn.

For a cross-layer product defect, use source inspection as the default diagnostic
route before another graphical/client run. Read the affected authoritative
transitions and their callers, persistence/recovery, projection, physical
observations and output/custody edges; record concrete contradictions and repair
them together. Use small focused tests to check uncertain logic. Do not use a
client run to rediscover a defect already visible in code, or as a substitute
for following the full source path. Once the source path is coherent and the
remaining question genuinely needs runtime/player evidence, the current
executor personally runs the relevant client check and inspects its result.
This is an ordering and ownership rule, not a demand to prove source correctness
with certainty or a ban on a discriminating runtime probe when code alone cannot
answer a specific question. Do not delegate routine client debugging to the
user; ask for human product judgement only where it adds distinct value.

Trace the affected lifecycle end to end before dividing its repair into local
verification cycles: admission/selection -> physical execution and observation
-> unload/interruption -> COLD continuation -> HOT return -> terminal/successor,
including the changed persistence and resource edges. Inspect the real callers
and authoritative transitions, not only the helper currently being edited.
Repair the source-proven connected contradictions as one coherent increment;
do not repeatedly discover the next predictable adjacent mismatch through tests.
This is a scoped source review, not another repository-wide audit or a demand
for certainty before editing. During that increment, compile when useful and
run a focused test only for a named unresolved question or the completed changed
contract. Do not launch a verification cycle merely because one helper is done.
Once the path is coherent, prioritize its integrated product check over more
isolated confirmations; reuse unchanged green evidence. A passing local boundary
is not an end-to-end result and does not justify postponing the affected product
loop until every independent family has been exhaustively retested.

The user's refined 2026-11-13 repository-indexer instruction requires active,
question-driven use for cross-component ownership/lifecycle, migration, impact
and analogous-code discovery, including semantic search. Preserve the vendor's
local graph and prefer native incremental updates after relevant coherent edits
when changed graph facts are needed. Report scope and freshness explicitly;
HEAD changes alone do not invalidate identical source. Stale results are useful
navigation hints only: verify changed dependencies in current source. Queries,
tests and task closure must not wait for mandatory global reindexing. Static
context and direct source analysis remain available during index failure or
refresh. This does not make the graph authoritative or require repeated scans.

Workflow autonomy takes precedence over historical method prescriptions in
orders and tooling guides: no compulsory all-tools onboarding, context-query
sequence, per-edit native run or report ceremony. Choose methods for the current
question. This does not waive technical invariants, applicable integration/release
gates or evidence required for a claimed player-visible result.

This precedence includes current skill/tool wording, not only archived orders:
instructions to query a map, invoke a selector, read an unchanged file again or
run a particular test first are not mandatory method gates. Read selected
skills fully, retain their technical and safety constraints, and choose
the actual diagnostic method independently. Project-local reference selection
is demand-driven; host-required skill instructions remain binding. Exploratory client observations
are allowed but cannot be presented as repeatable native acceptance. Record
material decisions/results, not a separate checklist or receipt for every edit.

No additional workflow gate may be inferred from an old work order, run number,
checklist or skill example. When method wording conflicts with this autonomy,
retain its substantive safety/acceptance requirement and omit the prescribed
ceremony. Do not remove product criteria or weaken a failing test under this rule.

Classify failures as product, method, infrastructure or missing delivery metadata.
Do not suppress failures, inflate timeouts to conceal non-progress or repeat
unchanged attempts blindly. An evidenced harness deadline error may be corrected
with a finite hang bound and unchanged semantic acceptance; this requires no
separate permission and is not proof that the product works.
A rerun is appropriate when it can resolve a material remaining risk or follows
a relevant correction. Recover missing receipt facts instead of repeating sound
work for paperwork. Reuse accepted F0.VA/VB/VC tooling and dependency-valid evidence.
Parallelize independent matrix lanes when available workers and isolation make
that materially faster. Worker count is an execution choice, not a prerequisite
for diagnosis or acceptance; workers and speed ratios are not product criteria.

Select focused checks and negative/recovery cases for changed behavior, not
for each edit or touched file. Existing dependency-valid coverage is reusable;
neither a documentation edit nor a private checkpoint triggers a new campaign.
Applicable full gates run at integration milestones/releases, not every edit
or private checkpoint. Commands and module additions are in release-verification.
Documentation-only feedback uses patch hygiene and the affected contract check,
not the entire simulation/tooling gate. Shared `guardrails`/`check` retain source
safety and architecture checks; independent visual-generation experiments have
their own scoped gate. Test deletion selects compilation of the retained
inventory, never a filter for the removed class. A path keyword cannot choose
a native campaign; unknown ownership requires explicit engineering selection,
not automatic execution of the complete milestone gate.
Do not widen a test campaign simply because a helper changed; do not omit an
affected boundary merely to obtain a green result.

Assess cumulative cost and information gain when results stop changing the
diagnosis, including context/report overhead. Keep useful existing command
timings/results, not a new logging framework or scheduled self-report ritual.
When work stalls, change the causal model or diagnostic method and communicate
the actual impasse/options. No fixed hourly review, two-hour reporting deadline
or artificial timeout governs a demonstrably useful operation.
Renaming a task, agent, revision or run never resets cumulative blocker cost.

## Evidence and completion

Source existence, unit/integration correctness, native behavior and human
comprehension are distinct. Bind each claim to its actual subject, artifact and
evidence scope. An intermediate phase, final inventory, clean new world or total
passing count does not prove the promised lifecycle.

Tests assert semantic transitions, not arbitrary sleeps. Wall-clock deadlines
detect hangs; canonical ticks and acknowledgements establish domain causality.
Native fixtures/diagnostics must not force-load chunks, edit canonical outcomes,
fabricate receipts or repair the subject. Isolated unit tests may construct
initial state. Runtime observability remains read-only, never another authority.

For player-visible corrections, the exact product candidate must resolve the
strongest known contradiction through the real affected composition. Applicable
terminal gates establish a RELEASE_CANDIDATE. Before HUMAN_CANDIDATE, join the
authorized exact deployment with an ordinary graphical full-pack client, follow
the complete relevant story through its terminal/successor outcome, capture
readable distinct frames and inspect them. Require the existing semantic
progress oracle/correlated evidence, not logs or endpoint snapshots alone.
Passing this preflight does not infer human M3, co-op or clean-room acceptance.

Task-owned graphical test clients are on-demand, not background observers.
Limit disposable pilot clients to20 FPS, including after profile preparation;
leave human players' profiles unchanged. After each bounded check, stop the
task-owned client and its private display and verify their processes exited.
Keep them connected only during a named ongoing check or explicit user request,
not while reading code, preparing fixes or waiting between checks. Do not stop
the live server or other users' clients as part of this cleanup.

Correlate user observations to source/JAR/service/world identity. A mismatch is
a delivery incident; a matching observation is product contradiction. Do not
answer it with unrelated green tests or a new world. Human diagnostic help is
allowed when materially cheaper/more discriminating: state the current identity,
hypothesis and smallest useful observation; do not use the user as a repetitive
regression runner.

Formal candidate promotion and diagnostic access are different operations.
No complete automated promotion receipt or full lifecycle run is a prerequisite
for a useful exploratory inspection or targeted human diagnostic check. State
what remains unverified; do not turn diagnostic access into a readiness claim.
Existing deployment authority and operational safety still apply.

Completion accounts for every existing criterion, required negative/recovery
case and retained contradiction. Narrower or missing evidence stays unproved.
No mandatory ceremony, separate reviewer, evidence table, mutation campaign
or single monolithic carrier. Report changes, decisive verification, remaining
scope and owned-process state. Do not claim completion because work is expensive.

## Safety, resources and handoff

Standing delivery authority (user, 2026-10-18): complete implementation with a
reviewed scoped commit and deployment of the verified build to the disposable
test server, unless the current request explicitly excludes either operation.
Use a clean detached source ref and the existing server-operation safeguards;
verify the actual installed artifact and fresh runtime. This applies to completed
increments, not every intermediate edit. Preserve unrelated WIP and commit each
repository separately. Push remains separately authorized. An unresolved safety
or verification blocker must be reported, not silently bypassed or described as
successful delivery. Diagnostic deployments retain their explicit evidence limits
and must not be presented as full product acceptance.


Standing user instruction (2026-11-13): before switching tasks or starting a long
experiment, preserve the current task's uncommitted progress in a reviewed,
scoped private checkpoint commit. State known failures and unverified behavior
explicitly; a checkpoint does not claim readiness or require full release gates.
No checkpoint is needed when there are no task changes. Creating a commit does
not itself require an index refresh.

Preserve dirty WIP, histories and unrelated services. Repository access is not
permission to publish, deploy, reset or delete unrelated data. Confirm real
operational targets and existing grants; follow server-ops for authorized work.
No unrelated destructive cleanup or push is implied by this protocol. Test-world
reset follows the separate standing disposable-world authority in AGENTS.md.

Choose isolated run directories to avoid collisions and preserve relevant
evidence; their count is not a workflow gate. Retained raw proof storage is
capped at 64GiB absent an explicit exception. Check capacity
before heavy work or on concrete risk. Retain compact evidence and reclaim only
exact authorized disposable targets; preserve disputed evidence and source.
Report material deletions and recoverability.

At interruption, preserve WIP/evidence and record the actual last action,
remaining blocker and exact running-process handle. Stop only task-owned
processes when authorized. A wait timeout alone does not justify restarting.
