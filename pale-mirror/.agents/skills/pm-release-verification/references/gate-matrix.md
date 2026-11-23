# Verification scope reference

Add relevant evidence to the claimed integration/release result; this table is
not an automatic test plan. The executor selects checks using the
[protocol](../../../../docs/engineering-agent-protocol.md) and reuses valid evidence.
Historical stages or filenames do not independently select a campaign.

| Affected boundary | Evidence to consider |
| --- | --- |
| Domain/state/recovery | Focused behavior and meaningful wrong/stale/recovery cases; reject incompatible schemas under the no-save-migration policy |
| NeoForge runtime | Relevant native slice, packaged JAR; real stop/recovery when changed |
| Visuals/genesis/NBT | Relevant build/GameTests or integration harness; actual compiled/settled structure evidence where claimed |
| Rail/Create | Affected integration harness and real control run for the promised behavior |
| Threat adapter | Exact-version adapter, provenance/health and missing-adapter behavior |
| Client UI | Real client/image at relevant resolution; server revalidation of submitted actions |
| Performance | Whole-path work and correctness; measured before/after for claimed gains, JFR for unresolved attribution |
| Formal product release | Applicable promised outcomes, graphical/player-comprehension/co-op evidence at its declared scope |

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
