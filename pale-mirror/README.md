# Pale Mirror

Pale Mirror owns the Frontier V3 simulation for Far Frontier. The pure Java
owners control actors, resources, production, navigation and recovery. NeoForge
bridges observe and materialize their physical effects. Frontier V3 is the sole
supported simulation; Reference, SourceGraybox and the earlier campaign runtime
have been retired. Their implementation remains available in Git history.

Canonical engineering instructions and the active ledger are in
`/home/rd/proj/pm-governance/pale-mirror/`. This checkout's entry files redirect
there. The ledger selects the current implementation and test runtime.

## Build and checks

Java 22 is mandatory. Build the paired main and asset modules:

```bash
./gradlew :pale-mirror-neoforge:build :pale-mirror-visuals:build
```

`pale-mirror-frontier` contains the current pure model and its tests.
`pale-mirror-neoforge` packages the native bridges and current runtime.
`pale-mirror-visuals` supplies curated structures, models, textures and animation;
its pinned authored assets are verified before a server world opens.
`pale-mirror-navigation-native` supplies the native navigation kernel.
`pale-mirror-runtime-libraries` isolates the shared actor runtime dependencies.

Focused Minecraft checks retain explicit launch routes:

```bash
./gradlew :pale-mirror-neoforge:runFrontierV3SceneGameTestServer
./gradlew :pale-mirror-neoforge:runFrontierV3EconomyGameTestServer
./gradlew :pale-mirror-neoforge:runFrontierV3ReferenceGameTestServer
```

The last task checks current physical reference-container semantics, including
custody and recovery; it does not run the retired Reference simulator.
The ordinary GameTest run also retains current agricultural/calendar checks.
These runs use disposable build directories. Native pilot scenarios and their
execution tools live under `tools/frontier-v3-test-pilot/`.

## Running and inspecting

Use the pack repository's installation and server-operation scripts for the
paired artifacts. A development `core-only` profile omits the asset-mod
requirement; it does not select another simulation. The product profile requires
the current asset bundle and its actual content dependencies.

The operator command `/pale_mirror v3 inspect status` exposes current runtime
identity and owner/recovery diagnostics. Startup refuses unsupported historical
save markers before opening their state. It never converts or deletes those
saves. Existing V3 physical reference-mutation protocols, generation plans and
container custody remain supported.

The test cleanup execution journal is in governance at
`docs/analysis/test-cleanup-20261215/`. Historical audit packages are immutable
baselines; they do not describe the current supported command surface.
