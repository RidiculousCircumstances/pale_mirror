# Verification scope reference

Add relevant evidence to the claimed integration/release result; this table is
not an automatic test plan. The executor selects checks using the
[protocol](../../../../docs/engineering-agent-protocol.md) and reuses valid evidence.
Historical stages or filenames do not independently select a campaign.

| Changed boundary / question | Routed check | When it is required / evidence boundary |
| --- | --- | --- |
| Documentation or governance only | `git diff --check`, affected links/config validator | Validate the changed contract; no simulation or server deployment solely for prose |
| Pure Java logic, source-set ownership, state/recovery | `./gradlew :<owning-module>:test --tests '<affected-class>'` | Preserve meaningful wrong/stale/recovery cases; compile all actual consumers after source moves |
| Shared architecture / integration milestone | `./gradlew guardrails check` | Applicable broad integration check, not after every local edit; existing failures stay visible |
| Main runtime artifact | `:pale-mirror-neoforge:jar :pale-mirror-neoforge:verifyPackagedJar` plus affected native slice | Package identity and actual runtime boundary; stop/recovery where changed |
| Visuals, authored genesis or NBT | `:pale-mirror-visuals:test --tests '<affected-class>'`, `:pale-mirror-visuals:jar :pale-mirror-visuals:verifyVisualsJar`; relevant GameTest/harness | Compare authored output/order; use actual materialization evidence for a materialization claim; main/API and Visuals are delivered as a verified pair |
| Native pilot / operational JavaScript | `node --test tools/frontier-v3-test-pilot/test/<affected>.test.mjs` | Pure transport/receipt/process tests first; actual native scenario only for the unresolved native premise |
| Annual or scale behavior | `:pale-mirror-frontier:frontierV3AnnualAudit` / `:pale-mirror-frontier:frontierV3ScaleAudit` | Explicit `annual-audit` / `scale-audit` suites, excluded from ordinary frontier `test`; use for a specific long-horizon/pressure question |
| Visual/model authoring toolchain | `./gradlew verifyVisualTooling` or the affected tool test | Separate experiments/tools route; not an ordinary Java/check dependency |
| Rail/Create or threat integration | Affected integration/native scenario with the exact adapter/version | Actual control/health/provenance behavior and missing-adapter refusal where relevant |
| Client UI / physical visual claim | Real client and inspected fresh image at the claimed scope | Server revalidation of user actions; component-only success does not prove rendering or comprehension |
| Performance | Whole-path correctness and measured before/after; JFR for unresolved attribution | Same inputs/conditions; neither pure unit success nor an endpoint alone establishes a gain |
| Formal product promotion | Applicable release criteria and exact-candidate evidence | Includes declared graphical/player/co-op outcomes; diagnostic deployment is a narrower claim |

The main module graph contains the five projects explicitly included by `settings.gradle`:
frontier, neoforge, visuals, navigation-native and runtime-libraries. Visuals now
supplies immutable assets; the historical Domain and root adapter API are retired.
Builds under `tools/vibecraft/client-mod` and explicit tool init scripts remain
separate entry points. Gradle executes a shared task dependency once per graph:
a repeated `dependsOn` edge alone is not duplicated verification. Validator unit
tests and validation of the actual repository use different inputs and are both
retained. Module `check` keeps its packaging and architecture obligations.

## Private image-to-3D reference acceptance

Only when authentic supplied-reference integration or human likeness is in scope,
use the authorized private reference input from implementation `pale-mirror/`:

```bash
PALE_MIRROR_HARVESTER_REFERENCES=/absolute/private/reference-root ./gradlew verifyHunyuan2mvSuppliedReferenceIntegration --no-daemon
```

The path is an example, not a fixture. Missing/wrong/changed input must fail when
this check runs; public negative tests do not replace authentic positive evidence.
Revalidate relevant tool/wiring/reference changes, otherwise reuse accepted
identity-bound evidence. Never publish private images or derived fixtures.
Unrelated economy/navigation integration does not require this experiment's gate.
