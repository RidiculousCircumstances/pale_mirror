---
name: pm-modding-research
description: Research an unfamiliar Minecraft/NeoForge mechanism or external modding tool for Pale Mirror, using version-matched primary sources and the local Universal Modder knowledge base. Use for a concrete unresolved technical question, not routine edits.
---

# Research before inventing an integration

Frame the unresolved question with Minecraft/loader version and actual symbol
or symptom. Choose local engine source, official documentation or upstream code
and issues according to that question. Universal Modder field notes are useful
leads, not authoritative project contracts or proof of our bug.

```bash
/home/rd/.local/bin/pm-um kb search "neoforge"
/home/rd/.local/bin/pm-um kb search "collision"
```

Check exact build/loader/platform before reusing advice. Search exact exceptions
and symbols rather than generic symptoms. For dead primary links, use archived
copies with their dates. A forum claim or snippet requires source confirmation;
contradictions remain visible. Do not execute downloaded examples blindly.

End when evidence supports a concrete decision or exposes a specific gap. Record
only reusable facts and material decisions in the existing project docs; do not
create another MODLOG or mandatory research report. No background research loop,
public knowledge-base contribution or source upload is implied.

Curated notes, upstream pin and CLI limits are in
`/home/rd/proj/pm-governance/pale-mirror/docs/modding-assistance.md`.
Adapted from Universal Modder `game-research-websearch`.
