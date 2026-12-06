---
name: pm-engine-source
description: Inspect actual Minecraft/NeoForge dependency code for Pale Mirror when navigation, collision, containers, events or chunk behavior is unclear. Uses the imported ModLens compile snapshot; not a replacement for reading current Pale Mirror source or runtime evidence.
---

# Inspect the actual engine boundary

Use `pale-mirror-modlens.pm_modlens_project`: `classes` locates a class,
`source` returns bounded lines, `members`/`bytecode` inspect its binary, and
`info` identifies the snapshot. `search` covers supplied sources and cached
decompiles, not every binary. A miss is not proof of absence.

CLI fallback (available without refreshing the MCP catalog):
```bash
node /home/rd/proj/pm-governance/pale-mirror/tools/engineering/modding/modlens.mjs --query '{"action":"classes","query":"PathNavigation","limit":10}'
```

Follow the concrete Pale Mirror caller into the exact dependency implementation.
Distinguish semantic goal arrival from native node arrival, support block from
feet/contact position, and compile transformations from runtime mixins. Keep
version, class, method and relevant lines with a finding. A source-level
counterexample can justify repair; an analogy to another mod cannot.

The imported environment is immutable and dependency-oriented. Current project
source remains authoritative for WIP; use rg/Serena/repository context for it.
Re-export when dependencies, mappings, ATs or compiled project dependencies
change. Never upload the bundle, key or decompiled game code. No game launch,
new test suite or full decompilation is required merely to use this capability.

Setup, refresh commands and curated upstream references:
`/home/rd/proj/pm-governance/pale-mirror/docs/modding-assistance.md`.
Adapted from Universal Modder `reverse-engineering`; project governance wins.
