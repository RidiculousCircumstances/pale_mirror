---
name: pm-release-verification
description: Verify Pale Mirror artifacts and claim-specific integration or release readiness. Use for packaging, release audits or checking an implementation before delivery; ordinary edits do not trigger full release verification.
---

# PM Release Verification

Use the current assignment and the
[execution protocol](../../../docs/engineering-agent-protocol.md) to select
checks. Reuse unchanged context/evidence. This skill does not assign reviewers,
require an approval step or turn a private checkpoint into release acceptance.

## Select the affected checks

Trace the changed production boundary and its claimed result. Select only
relevant rows from [gate-matrix.md](references/gate-matrix.md). For formal product
acceptance consult the current assignment and its active V3 acceptance criteria.
The retired campaign release audit is historical evidence, not a supported-profile gate.

Available commands include:

- Patch/document hygiene: `git diff --check`; validate affected links, configuration
  or documentation contracts. Run an applicable guardrail if its inputs changed.
- Java logic/integration: focused tests and the affected modules' checks.
- Shared architecture/full integration: `./gradlew guardrails check` when that
  scope is due, rather than after every local correction.
- NeoForge packaging: `./gradlew :pale-mirror-neoforge:build
  :pale-mirror-neoforge:verifyPackagedJar`.
- Native integration: relevant GameTest slice or
  `:pale-mirror-neoforge:runGameTestServer` for an affected broader boundary.
- Visuals assets: `:pale-mirror-visuals:test` and
  `:pale-mirror-visuals:verifyVisualsJar`. Active V3 materialization/restart checks
  belong to the NeoForge scene boundary; the retired Visuals simulation harness
  is no longer a supported command.

These are available gates, not a docs/small/critical file-label pipeline. Run
applicable broader gates at integration/release milestones; reuse valid unaffected
results. A concrete remaining risk may justify broader checking. An unavailable
required gate stays unproved; narrowing the claim does not make a failed gate green.

## Bind the claim to evidence

For a diagnostic deployment, verify the artifact and affected behavior at the
reported scope. Formal product promotion is not a prerequisite to useful diagnosis.
For formal release/product acceptance, satisfy the applicable full criteria for
the exact candidate, including native recovery or graphical full-pack evidence
where required. Component success alone does not establish physical behavior,
player comprehension, co-op or clean-room usability.

Inspect the scoped diff/staged files and preserve unrelated WIP. Commit/delivery
authority comes from AGENTS.md and the current user request; this skill creates
no push authority. Report source/artifact identity, decisive checks and their
results, remaining limits and actual runtime identity when deployed. Use
`pm-test-server-ops` for authorized publication, install and restart operations.
