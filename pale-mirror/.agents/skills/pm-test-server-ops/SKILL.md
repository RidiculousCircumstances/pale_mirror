---
name: pm-test-server-ops
description: Publish, install, restart, reset or diagnose the Pale Mirror test server and pack. Verify actual runtime identity and readiness; governance-only edits do not require deployment.
---

# PM Test Server Ops

Authority and world-preservation policy are in canonical AGENTS.md and the current
assignment. Use the ledger to locate the implementation and current target, then
confirm mutable runtime facts from configuration/processes. Consult the relevant
parts of [operations-map.md](references/operations-map.md); retain unchanged context.

## Deploy a coherent verified increment

- Confirm the code/pack repository roots, service/runtime directory, `level-name`,
  exact world/database targets and source/artifact identity. Never operate on a
  path inferred solely from an old transcript. Inspect relevant logs/capacity.
- Verify the affected artifact with `pm-release-verification`. Publish/install
  through existing pack-owned scripts. Validate the pack index and affected hosted
  URLs before stopping the server. Client installers change only for affected
  client mods/configuration, pack metadata or installer logic.
- Complete authorized game-code delivery without asking again. Deploy coherent
  verified increments, not every intermediate patch. A compatible update preserves
  the world/database and prepared inputs through normal joint save/restart;
  explicitly bind retained state to the new artifact rather than bypassing
  identity checks. Diagnostic builds need no formal release promotion; state
  their unverified scope. A source-only or paused-goal assignment takes precedence.

## Reset only the intended disposable world

For an authorized fresh-world case, resolve the exact world/database targets,
stop normally and verify shutdown before reset. No additional backup/confirmation
ceremony is required for disposable data. Reject broad/unresolved targets, globs,
empty variables or deletion through `$HOME`/`~`. Preserve source histories,
unrelated worlds/services and evidence needed for an unresolved question.
Install required datapacks/configuration before new-world startup.

## Prove the result

Verify the actual Java process/service and listening port, fresh log timestamps,
NeoForge/Pale Mirror load, ready state and absence of a new crash loop/quarantine.
Bind installed checksum/source ref, process start and exact world/database identity.
For a new world also verify seed/catalog/genesis. A successful command or old
`Done` line is insufficient.

Report actual deployment and necessary client action. Correlate a user defect's
wording, coordinates/time and artifact/world identity before distinguishing stale
delivery from a product fault. A targeted human retest is diagnostic access;
call it product acceptance only after the applicable criteria are satisfied.
