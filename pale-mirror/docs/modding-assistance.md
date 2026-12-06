# ModLens and selected Universal Modder assistance

Accepted tooling-only integration, 2026-10-15. Canonical execution protocol and
product contracts retain authority. No game/server change, new test campaign,
second ledger, external source upload or public contribution is implied.

## Installed capabilities

- ModLens `@creeperhost/modlens-mcp@1.6.29`, local package under
  `/home/rd/.local/share/pale-mirror-tools/modlens-1.6.29/` with npm lockfile.
  Registry integrity:
  `sha512-7qYbMAIn1e27D2401CcuGmxH80UfCy/XeKhEuFrjnJ+jvkiQSUEyOTsMzCSciZQxLVJWCwlBCYTojSeb7aCmNA==`.
- Universal Modder MIT source/knowledge pinned at
  `23902ef42e8ea9b077bfbbf6911eb8ea0348e55a`, checkout
  `/home/rd/.local/share/pale-mirror-tools/universal-modder-23902ef/`.
  Isolated adjacent `universal-modder-23902ef-venv`; `pm-um` is a symlink to
  governance `tools/engineering/modding/pm-um`. No floating update at launch.
- Original selected skills installed by the official skill installer into
  `/home/rd/.local/share/pale-mirror-tools/universal-skills-23902ef/` for reference,
  NOT automatic discovery. The short project adaptations below are authoritative
  for local use; upstream instructions do not replace the execution protocol.
- No fal credentials, paid generation, Windows input bridge, remote ModLens,
  embedding service, game Java agent or additional database service enabled.

Reinstall from the pinned npm version (retain the installation's package-lock),
and the pinned Git commit, not `latest`/`main`. For Universal Modder, create the
dedicated venv, install `universal-modder-requirements.txt`, then install its
checkout editable with `--no-deps` so `um.kb` can find the adjacent knowledge.
The FFmpeg executable supplied by imageio-ffmpeg is linked as `bin/ffmpeg` inside
that venv only. `pm-um` resolves commands through that isolated bin directory.
Canonical skill folders are symlinked individually into `~/.agents/skills`;
do not link the upstream generic skills as a second set of active instructions.
Host MCP configuration invokes `node tools/engineering/modding/modlens.mjs
--mcp` by its absolute governance path and allowlists `pm_modlens_project` only.
No change to model, approvals or sandbox settings is part of this integration.

## ModLens: actual compile environment

Host config: `/home/rd/.config/pale-mirror-tools/modlens.json`.
Cache: `/home/rd/.cache/pale-mirror-modlens`. Project snapshots use upstream's
private filesystem store, not an always-running SQL service. Node24/JDK21.

The MCP name is `pale-mirror-modlens`, tool `pm_modlens_project`. Its thin local
adapter delegates directly to pinned upstream `projectAction`, keeps the private
project key out of tool arguments/logs, and exposes only `info`, `classes`,
`source`, `search`, `members`, `bytecode`. No imports, uploads or runtime control
are exposed to the agent tool. Native ModLens also has other capabilities; they
are not claimed as configured here. No custom indexing/search implementation.

Long-lived sessions can use the identical query owner through CLI:

```bash
node /home/rd/proj/pm-governance/pale-mirror/tools/engineering/modding/modlens.mjs --query '{"action":"classes","query":"PathNavigation","limit":10}'
node /home/rd/proj/pm-governance/pale-mirror/tools/engineering/modding/modlens.mjs --query '{"action":"source","className":"net.minecraft.world.entity.ai.navigation.PathNavigation","startLine":225,"maxLines":45}'
```

Environment `ac5901effb63c8add2e7c49e51ec16803ded5b4fa4ce09c982f62b9aa90c1075`
was exported from active `pale-mirror-neoforge:main` at source `31d2b1d1`, using
Gradle9.2.1 / ModDevGradle2.0.143 / NeoForge21.1.248 / Minecraft1.21.1 / Java21.
It includes the actual dependency classpath and prepared Minecraft sources.
The manifest reports zero AT files for this export; do not claim an AT test.

This is immutable compile-time evidence, NOT current uncompiled Pale Mirror
source, a runtime mixin/coremod view, a live server probe or every installed
runtime-only mod. Use existing rg/Serena/context for current project source and
existing runtime/pilot/JFR tools for execution. Source search covers supplied and
already decompiled sources; no match is not proof of absence.

### Deliberate refresh / worktree handoff

Re-export after changing dependencies, mappings, ATs or referenced project
outputs, or changing implementation checkout. Do not refresh on every question.
Resolve the active checkout from CONTINUITY.md; the example below was verified
there. It compiles prerequisite project outputs but does not launch Minecraft.

```bash
cd /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror
JAVA_HOME=/home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew \
  -I /home/rd/.local/share/pale-mirror-tools/modlens-1.6.29/node_modules/@creeperhost/modlens-mcp/scripts/gradle/modlens.init.gradle \
  :pale-mirror-neoforge:modlensExport --no-configuration-cache --no-daemon --max-workers=2
JAVA_HOME=/home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 \
MODLENS_CACHE_ROOT=/home/rd/.cache/pale-mirror-modlens \
node /home/rd/.local/share/pale-mirror-tools/modlens-1.6.29/node_modules/@creeperhost/modlens-mcp/dist/launcher.js \
  --project import-local pale-mirror-neoforge/build/modlens/main/environment.zip \
  --key-file=pale-mirror-neoforge/.gradle/modlens/project-key.txt
```

Update host config with the returned environmentId, projectRoot, keyFile and
sourceHeadAtExport. Restart only the MCP connection if it retained old config;
the CLI loads config per invocation. Never print/copy the key into a transcript.
Keep `.gradle`, environment bundles and decompiled dependencies untracked.
No upload or deletion of earlier snapshots is needed for normal refresh.
To disable, set this MCP registration `enabled=false`; CLI stays available.

## Selected skills and their boundaries

Canonical definitions are `.agents/skills/pm-*/SKILL.md` here; user-level symlinks
in `/home/rd/.agents/skills/` make the eight additions discoverable across the
implementation and pack worktrees without copying governance into either.
Descriptions restrict use to matching Pale Mirror questions. Skills are loaded
on demand, not a mandatory bundle or tool-invocation sequence.

| Project skill | Adapted upstream skill | Use |
| --- | --- | --- |
| pm-engine-source | reverse-engineering | Exact dependency/source boundary |
| pm-modding-research | game-research-websearch | Primary-source research, version checking |
| pm-field-notes | share-field-notes | Reusable evidenced lessons in existing docs |
| pm-client-investigation | game-automation | Existing pilot, actual player/packet path |
| pm-package-hygiene | publish-mod | Advisory distribution contamination checks |
| pm-mod-migration | port-a-mod | Explicit version/behavior migrations only |
| pm-video-review | showcase-video | Timestamped recording inspection or requested demo |
| pm-asset-preparation | asset-pipeline | Existing texture/icon preparation |

Upstream skill source:
<https://github.com/rehan-remade/universal-modder/tree/23902ef42e8ea9b077bfbbf6911eb8ea0348e55a/skills>.
License/attribution:
<https://github.com/rehan-remade/universal-modder/blob/23902ef42e8ea9b077bfbbf6911eb8ea0348e55a/LICENSE>.
Retained notice: `tools/engineering/modding/UNIVERSAL-MODDER-LICENSE.txt`.
Adaptations retain relevant technical knowledge, not upstream MODLOG mandates,
per-class tests, blanket original-bug fidelity, auto-push or showcase gates.

## Local knowledge and utilities

```bash
pm-um kb search "neoforge" --limit 5
pm-um kb show techniques/bridge-contracts-ownership-units-and-lifecycle.md
pm-um publish check /absolute/distribution-staging
pm-um sprite info /absolute/texture.png
pm-um video contact /absolute/take.mkv /absolute/contact.png --every 1.5 --cols 6
```

The wrapper fixes UM_KB to the pinned local checkout, avoiding silent network
refresh. Only kb search/show, publish check, sprite and video are exposed.
No kb sync/pr, backup/restore, game scanner, fal or Windows-control command.
The package-hygiene scanner is advisory: it inspects directory files, does not
unpack JARs recursively, and returns zero for warnings. Explicitly stage/examine
archive contents when needed; a clean lint is not release/security acceptance.
Video processing requires FFmpeg; this host uses the isolated imageio-ffmpeg
binary, not a system-wide package change. Keep output paths explicit and scoped.
Contact-sheet labels are approximate interval labels, not exact source-frame PTS;
use raw frames/log correlation for timing claims (observed in the utility smoke).
The selected skill installer pins source revision; CLI requirements are frozen
in `tools/engineering/modding/universal-modder-requirements.txt` for reinstall.

## Curated notes (read only the relevant one)

Relative to the pinned checkout's `knowledge/` (also accepted by `pm-um kb show`):

- `techniques/neoforge-1-21-1-gametests-for-mob-ai-real-survival-players-s.md`:
  nearby NeoForge version; mock-player mode, structure height, tick-zero and
  neighbouring-scene interference. Confirm exact target API before copying.
- `techniques/bridge-contracts-ownership-units-and-lifecycle.md`: ownership,
  generations, units, late/full channels and lifecycle; questions for our
  sim/Minecraft boundary, NOT a mandate to build an IPC transport.
- `techniques/a-scenario-harness-in-a-minecraft-fabric-dev-client-real-cli.md`:
  actual client packets/release launch vs direct methods. Fabric1.20.1 example;
  fixed waits and render flags are not our acceptance contract.
- `techniques/when-the-first-real-run-fails-suspect-the-oracle-re-deriving.md`:
  inspect raw evidence before changing product to satisfy a broken checker.
  Upstream is in-progress; corrected live rerun not established there. No new
  mutation-test campaign follows merely from reading it.
- `games/minecraft/neoforge-26-2-modpack-audit-perf-mods.md`: profiling lessons
  and repeated geometry scans. Different Minecraft/Java versions; no automatic
  patch/mod adoption or transferable speedup claim.
- `skills/mod-any-game/references/engines/minecraft.md` in the checkout (outside
  knowledge): version-specific integration pitfalls, not the global mod-any-game
  workflow. No new game-recon pass for an already known project.

## Verification scope

One real Gradle export/import, dependency source/member queries, MCP handshake
and an actual read request, skill validation and small utility exercises verify
this integration. No live server/client, runtime acceptance, performance gain,
semantic embedding or full Universal Modder compatibility is claimed.
See the final receipt in `docs/modding-assistance-verification.md`.
