# Current test environment map

Resolve the implementation from canonical CONTINUITY.md. The values below are
operational leads; confirm mutable targets/process facts before acting. Reuse
unchanged repository/script context rather than rediscovering it for each command.

## Repositories and runtime

- Pale Mirror code: the canonical ledger's `Implementation:` path; the IDE checkout
  `/home/rd/proj/minecraft/pale-mirror` is not automatically the active source.
- Far Frontier pack: `/home/rd/proj/minecraft` (`pack.toml` is the identity)
- Disposable server runtime: `/home/rd/far-frontier-server`
- Live Frontier v3 service: transient user unit `far-frontier-v3-live.service`
- Client artifact host: user unit `far-frontier-client-host.service`
- Current server launch wrapper: `scripts/run-server-java22.sh`
- Current world property: read `server.properties`; do not assume `world`

## Pack scripts

- Validate pack: `scripts/validate.sh`
- Publish hosted client artifacts: `scripts/publish-client-artifacts.sh`
- Install/update server: `scripts/install-server.sh`
- Install Java 22 runtime: `scripts/install-server-java22.sh`
- Server smoke: `scripts/server-smoke-test.sh`
- Windows client: `scripts/update-client.cmd`
- macOS client: `scripts/update-client-macos.command`

Read a script before using it when arguments or destructive behavior matter.

## Runtime proof

Before attaching `jcmd`, JFR or another JVM diagnostic tool, resolve the actual
Java process from the current runtime/cgroup and verify `/proc/<pid>/exe`,
`cmdline` and `cwd`. The service `MainPID` can be a Bash/NeoForge launcher rather
than the JVM. The attach handshake can send SIGQUIT; targeting that wrapper can
terminate the service. Service identity and JVM identity are separate facts.

Check the user service, Java process, port from `server.properties`, and fresh
`logs/latest.log`. A valid start includes mod loading and the dedicated-server
ready line, not merely an active transient unit. For world reset, stop the unit,
resolve the exact `level-name` paths under the runtime, remove only those paths,
then start and verify new seed/catalog evidence.

For an explicit paired checkpoint that stays stopped, request native stop and
let `ExecStopPost` finish **before** invoking baseline `capture --already-stopped
--stay-stopped`. Holding the baseline operation lock across the service stop
prevents the after-stop hook from publishing its clean-save marker. Check the
capture report and clean-stop marker before changing artifacts; a verified paired
archive alone does not certify a compatible in-place restart.

`far-frontier-v3-live.service` is intentionally created with `systemd-run` and
`CollectMode=inactive-or-failed`. It disappears after `systemctl --user stop`,
so a later `systemctl --user restart` cannot recreate it. If it is inactive or
not found, launch the exact runtime again with:

```bash
systemd-run --user --unit=far-frontier-v3-live --collect \
  --working-directory=/home/rd/far-frontier-server \
  /home/rd/far-frontier-server/scripts/run-server-java22.sh
```

A genuinely fresh database must already contain the matching Pekko Persistence
`event_journal` and `snapshot` tables. The first-start hook checks their presence
in the selected database before admitting world generation. An empty database
created without the plugin SQL schema is not a ready persistence backend.

A genuinely fresh world has no checkpoint pointer. The start hook requires an
empty `ops.json` and `whitelist.json` plus enforced whitelist before this initial
bootstrap. Preserve prior access settings, wait for **fresh** registration/ready
evidence, stop natively to capture the initial joint point, restore prior player
access, then start through the normal hook. An old `Done` in `latest.log` is not
bootstrap readiness; bind the log/journal to this start attempt.

For an active native server, request Minecraft `stop` through authenticated RCON
and wait for the native saved-dimensions message and JVM/port exit before clearing
the transient unit. A wrapper-only systemd stop did not produce native save
confirmation during r276 deployment; an inactive unit alone proves no saved
Minecraft boundary. Preserve a diagnostic world when that boundary is uncertain.

Use `restart` only while that transient unit is already active. Always finish
with `scripts/frontier-v3-deploy-verify.sh`; an active unit or an open port by
itself is not deployment evidence.

## Detached release build

`pale-mirror-neoforge` reads the graybox disabled-mod catalogue from the
companion pack. A detached release worktree outside that sibling layout must
build with the verified pack input explicitly supplied; otherwise Gradle fails
before compilation. Use:

```bash
./gradlew -PfrontierV3GrayboxDisabledModsCatalog=/home/rd/proj/minecraft/config/graybox-disabled-mods.txt \
  :pale-mirror-neoforge:build :pale-mirror-neoforge:verifyPackagedJar
```

Bind the resulting JAR checksum to the clean detached source ref and verified
pack input. Its staging location alone neither proves nor invalidates identity.
