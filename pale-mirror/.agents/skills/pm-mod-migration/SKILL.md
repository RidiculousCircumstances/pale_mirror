---
name: pm-mod-migration
description: Plan or implement an explicitly requested Pale Mirror Minecraft/NeoForge upgrade or legacy-mechanic migration while tracking retained and intentionally changed behavior. Not a general requirement for routine refactoring.
---

# Migrate the accepted behavior, not legacy machinery

Pin source and target versions and identify the accepted product contract.
For v2 -> v3 the accepted v3 design wins; faithful preservation of old bugs,
companies, ledgers or retired runtime behavior is not a requirement.

Map affected old owners/callers to the new owner and classify keep/adapt/remove/
missing. Check that old code has live callers before treating it as required.
Account for inherited vanilla behavior, events, packets, recipes, side checks,
saved state and rendering only where affected. Extract substantial catalogs
mechanically instead of retyping values; respect order when it has meaning.

Read the actual target APIs with ModLens. Compile snapshots do not include all
runtime transforms. Preserve license boundaries for external references.
Choose checks for semantic changes and deployment behavior; no test per class,
build at every session start, mandatory layer-wide campaign or automatic push.
Record known deviations in the owning plan and current state in the sole ledger.
Fresh-world-only project policy remains in force; do not invent migration support.

Reference: Universal Modder `port-a-mod`, linked/pinned in
`/home/rd/proj/pm-governance/pale-mirror/docs/modding-assistance.md`.
