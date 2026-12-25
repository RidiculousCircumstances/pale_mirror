# Pale Mirror engineering rules

## Authority and continuity

Canonical governance is `/home/rd/proj/pm-governance/pale-mirror`.
Read this file and `CONTINUITY.md` at session entry or context loss; reuse
unchanged context during continuous work. The ledger's `Implementation:` line
selects the source checkout. Source-checkout entry files are redirects.

- The current user request and ledger determine the assignment and active goal.
  Historical orders, archived ledgers and old milestones do not add work or gates.
- This file owns standing engineering principles; the
  [execution protocol](docs/engineering-agent-protocol.md) owns workflow.
  `architecture.yml` and relevant product/domain contracts own technical outcomes.
  Current source establishes implementation, not proof of contract compliance.
  Resolve a source/contract mismatch explicitly within the task.
- Keep one factual, compact ledger: authority, implementation, current result,
  unresolved problem, next action, important evidence and running-process handles.
  Aim for about 1000 words, never more than 1000 lines. Replace superseded state;
  archive useful history with links rather than appending competing handoffs.
- Main implements. The only authorized subagent is the read-only
  [progress-reviewer](.codex/agents/progress-reviewer.toml), GPT-6.1-Sol/high,
  used as described in the protocol. Other delegation requires a user change.

During active work give concise material updates and a substantive report at
least every 10 minutes: what changed and was verified, stage of the full goal,
current work, decisions/reasons, blockers and next concrete result. Include
remaining work and an estimate for the nearest milestone and full goal with
basis/uncertainty. If timing cannot be estimated honestly, say what evidence
would enable it. Do not invent percentages or human-day conversions. Retain the
last substantive report time in the ledger; no reports are needed while idle.

## Engineering approach

- Map the affected process before fixing it: actual callers/owners, state,
  dependencies and resources, admission/transitions, waits and their wakeups,
  effects, interruption/recovery, completion and next iteration. For sustained
  operation include capacity versus consumption. Reuse valid maps; scope this
  to the causal chain, not the whole repository or a mandatory document.
- A reachable source contradiction or observed failure justifies correction;
  no client reproduction is required first. Distinguish facts, unknowns and
  hypotheses. Inspect dependency implementation when engine behavior is unclear.
- Deliver connected production slices. Repair predictable connected defects
  coherently instead of discovering each adjacent condition through another run.
  Helpers and infrastructure need a real consumer or concrete diagnostic use.
- You have discretion to change architecture and technologies within the task.
  Prefer systemic corrections to local workarounds. Prefer mature, maintained,
  performant solutions when their integration and operational cost fit; custom
  infrastructure needs an actual unmet requirement, not speculative generality.
- Reusable mechanisms belong to domain-neutral layers. Consumers supply typed
  data/policy; never route another domain through the first consumer's business
  owner. Each mutable fact has one authoritative owner. Shared coordinators own
  protocol, not participants' business decisions.
- Use the shared assigned-action scheduler for independent preparation of every
  admitted production or transport step, including new chains. Charge the job's
  settlement and retain a stable cursor key across yields. Heavy economic
  forecasts use the bounded forecast dispatcher; worker selection uses owner
  preparation. Resource mutations stay with their owners.
- Preserve typed authority, exclusive physical custody, valid interruption and
  recovery, bounded work/state and observable failures. Detailed
  [technical contracts](docs/engineering-technical-contracts.md) apply to the
  affected boundary; they are not a compulsory all-document reading list.

## Verification

The protocol owns [test selection](docs/engineering-agent-protocol.md#test-strategy-and-maintenance),
[game runs and acceleration](docs/engineering-agent-protocol.md#choosing-checks-and-game-runs)
and [claim boundaries](docs/engineering-agent-protocol.md#evidence-and-completion).
Choose the cheapest faithful check by remaining uncertainty; prefer static
analysis for source-resolvable questions. Reuse valid evidence, batch connected
changes, and avoid reassurance runs, fixed quotas or checks after every edit.
A decisive blockage redirects diagnosis rather than an unrelated long wait.

Permanent tests must detect a distinct reachable failure or required invariant,
assert observable behavior and add value beyond existing coverage. Keep meaningful
negative/recovery checks for changed semantics. The existing test inventory is
not a retrospective cleanup assignment; do not rewrite/delete it wholesale.

## Tools and references

Actively use Codebase Memory for cross-component ownership, lifecycle, impact and
analogous-code discovery, including semantic/similarity edges; use Serena for
precise Java symbols, references and edits. Confirm consequential findings in
current source. Check selected root, index scope/content freshness and LSP import
coverage. Empty/partial/stale results do not prove absence. Use native incremental
indexing after coherent source changes when updated facts are needed; no rebuild
per edit/query/commit. If unavailable, report relevant limits and continue with
source analysis. After a checkout handoff update the tool binding and verify it.
Use `safe_delete_symbol` only on fully imported sources with independent reference
checks and diff review. See [repository context](docs/repository-context-engine.md).

The [toolchain guide](docs/agent-assist-toolchain.md) routes economic dependency
graphs, activity tracing, player-free `hot_region`, VibeCraft layouts, existing
native pilot/setup, ModLens, retained runtime evidence and profiling. Prefer
these established tools when they answer the question; do not create a second
harness or invoke all tools ceremonially. Verify a live bridge before relying
on client capabilities. Bound task-owned clients to 20 FPS and stop them and
private displays after their check; leave human clients alone.

Project skills are under `.agents/skills/`; use only those relevant to an actual
unresolved question. Read selected skills fully and only relevant references;
retain unchanged context. Host-required skills still apply. In particular:

- Labour, idle time, productivity or planning lag: use `pm-economy-investigation`
  when source and retained evidence do not already resolve the question.
- Artifact/release checks: `pm-release-verification`.
- Publishing/installing, restarting/resetting or checking the test server:
  `pm-test-server-ops`.
- Native packets/rendering: `pm-client-investigation`; dependency behavior:
  `pm-engine-source`; unfamiliar external mechanisms: `pm-modding-research`.
- Foundry/materialization, visual acceptance and asset work: their scoped skills,
  routed by [modding assistance](docs/modding-assistance.md) and the skill catalog.

## Branches and checkouts

- `main` is the single integration branch for code and governance. It is checked
  out at `/home/rd/proj/pm-governance`, and that copy of `AGENTS.md` and
  `CONTINUITY.md` is the only live one; copies in other worktrees are not edited.
- One task or stage uses one short-lived branch `work/<task>` from `main` in one
  worktree at `/home/rd/proj/pale-mirror-work/<task>/code`.
- Merge into `main` after each verified stage instead of waiting for the whole
  task, and take new `main` into an open branch at least that often.
- Before a pause, commit unfinished work. After the merge, remove the worktree
  and delete the branch; keep a tag when a result must stay reproducible.
- Temporary control/comparison checkouts are removed when their run is recorded.

## Delivery and workspace

- Preserve separate governance, implementation and pack histories and unrelated
  WIP. Stage/commit each repository separately and inspect the staged diff.
  Checkpoints may retain known failures; they are not acceptance claims.
- Before a task switch or long experiment, preserve task WIP in a reviewed,
  scoped private checkpoint when changes exist. No full release gate or index
  refresh follows merely from making that commit.
- Complete coherent game-code increments with verification, a scoped Conventional
  Commit and test-server deployment unless the user excludes delivery. Do not
  deploy every intermediate edit. Governance-only changes need no game deployment.
  A push requires separate authorization. Report an actual delivery blocker.
- Deploy verified artifacts from clean identified source refs using pack-owned
  scripts; prove the installed checksum, target process, fresh startup and world.
  Diagnostic deployment does not require formal product promotion. See server ops.
- The agent manages the test world's lifecycle. Player progress is disposable.
  Choose a joint world/database restart, rollback or fresh world according to
  the experiment or recovery need. Standing authorization includes loss of game
  progress. Identify and stop the exact test runtime before replacing its state.
  Preserve experimental conditions when they matter to the question. Skip
  backward compatibility and save migrations for disposable worlds.
- Use the ordinary geographic world with terrain/settlements for integration.
  Flat fixtures remain useful for bounded checks, not proof of geographic adoption.
- New checkouts, staging and retained diagnostics belong under
  `/home/rd/proj/pale-mirror-work/` or the owning checkout's ignored `build/`.
  Do not create top-level `/home/rd/proj/pm-*` directories. Preserve source,
  histories and useful evidence; touch no unrelated services. Watch RAM/capacity
  during heavy work. Raw retained proof storage is capped at 64 GiB unless the
  user authorizes an exception; cleanup must target exact disposable artifacts.
- Check allocated size and free space before heavy captures, checkouts or staging
  and include temporary copies and derived indexes in the estimate. Leave 64 GiB
  free on the project filesystem. Keep concise findings and remove regenerable
  task data before adding more if a budget is reached. Installation and checkpoint
  writers enforce their own retention limits in the pack repository.
