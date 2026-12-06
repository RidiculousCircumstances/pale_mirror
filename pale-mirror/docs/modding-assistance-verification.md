# Modding assistance installation receipt — 2026-10-15

Scope: developer tooling only; no game feature, deployment, restart, new world,
runtime agent or broad test campaign. Main executor alone. No commit/push asked
or performed. Historical WIP in governance and original checkouts preserved.

## ModLens

- Registry package1.6.29 installed under the pinned isolated prefix; npm lockfile
  retained there. Local Node24.18.0 and JDK21 selected explicitly (system Java17
  was not changed).
- Actual active project Gradle export succeeded in8s, 6tasks/5up-to-date, using
  ModDevGradle2.0.143/NeoForge21.1.248/MC1.21.1/Gradle9.2.1. Only dependency
  preparation/export; no game launch or test run.
- Imported environment:
  `ac5901effb63c8add2e7c49e51ec16803ded5b4fa4ce09c982f62b9aa90c1075`.
- Real CLI class lookup found PathNavigation/GroundPathNavigation; supplied
  source returned `origin=gradle-sources`, including width-dependent waypoint
  admission and Forge's MC-94054 patch. Search for `canCutCorner` returned actual
  source lines and its limited search-coverage declaration.
- Real stdio MCP initialize/list/call passed through the configured adapter.
  Verified source and binary-member queries against the same snapshot;
  `upload_begin` rejected. Private key absent from schema and success/error
  output. `codex mcp get pale-mirror-modlens` confirms the single-tool allowlist.
- The original long-lived TUI tool catalog has no new ModLens tool yet. CLI
  works now; a refreshed/new MCP session uses the registered stdio adapter.
- Upstream downloaded binary-inspection helper `mcsrc-indexer.jar` SHA256:
  `453f1686b8653dcdd5c4c29e740987d3e07c7be9ed3a7fc3b0451eb2bab66a62`.
  No whole-mod/whole-game decompilation performed. On-demand decompilation of
  dependencies without supplied source remains an upstream capability, not a
  separately verified claim in this receipt.

Detailed local receipts are in the active implementation `build/`:
`modlens-export.log`, `modlens-import.json`, `modlens-members.json`,
`modlens-mcp-verification.json`. No credentials/game sources committed.

## Universal Modder and skills

- Checkout pinned23902ef42e8ea9b077bfbbf6911eb8ea0348e55a, clean detached state.
  Eight original skills fetched with the official installer match the pinned
  checkout byte-for-byte. Originals are reference-only outside discovery paths.
- Eight adapted governance skills pass `skill-creator/scripts/quick_validate.py`.
  Eight distinct user discovery symlinks resolve to those canonical definitions.
  No upstream mod-any-game/recon/fal/mashup workflow installed into discovery.
- Local `pm-um kb search` and `kb show` successfully read the actual pinned
  NeoForge/bridge notes; no network synchronization required. `kb sync` rejected
  by the scoped launcher as intended.
- `sprite info` read an existing256x256 project texture without modifying it.
- `publish check` inspected the existing one-JAR build output directory:
  zero failures, warning for missing README. This only proves scanner operation;
  the scanner does not unpack JAR contents and warning exit status is zero.
  No release, license or exhaustive secret-scan acceptance is claimed.
- Isolated imageio-ffmpeg0.6.0 provides FFmpeg7.0.2 (no system package change),
  executable SHA256:
  `e7e7fb30477f717e6f55f9180a70386c62677ef8a4d4d1a5d948f4098aa3eb99`.
- A2-second synthetic test-pattern video was probed correctly (320x180/10FPS)
  and converted to a4-frame contact sheet, personally inspected. Output lives
  in ignored build/modding-tools-{smoke.mp4,contact.png}. This is utility
  verification only, not Minecraft visual acceptance. The FPS-filter sample
  uses approximate labels:0.0s showed embedded0.2s, so exact PTS/tick inference
  is explicitly forbidden in the adapted video skill.
- Python dependencies frozen at numpy2.5.4/pillow12.3.0/pyyaml6.0.3 and the above
  imageio-ffmpeg version. No API keys, paid model calls or public submission.

## Boundaries and process state

Node syntax checks, shell syntax check, Codex TOML parsing, skill validation and
governance diff hygiene passed. Source implementation remains clean. Pack has
only its pre-existing untracked `.f0v-baseline/`; original nested source retains
its pre-existing historical documentation WIP. New changes belong to canonical
governance and local developer-tool configuration/installations only.

All installation/export/query/smoke child processes finished; no background
ModLens server, game client or new JVM retained. Existing live server still has
PID1200512 / invocation596f497b7e5846bd8b22d91c4026c674, started21:36:43+05.
This proves it was not restarted, not a fresh product-health/performance check.
