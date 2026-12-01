# Retire external gameplay stage coordination

The game owners remain authoritative. Temporal is removed from the runtime,
source build and joint-checkpoint composition; no replacement workflow service,
canonical store, polling bridge or compatibility path is introduced.

## Dependency and behavior map

- Production: the economic owner chooses and allocates a StationSupplyOrder;
  PersistentProductionStation accepts Prepare, the household obtains a worker
  grant/approaches, and station attendance starts the executable batch. Keep
  those typed checks and stock/authority/body publications. Remove the external
  submit/prepare/BAKE permission gate. Existing stock/port capacity bounds output.
- Output: stock owns successful recipe transformation and confirmed TAKE/PLACE.
  Households, logistics and caravans use actual available lots and allocations.
  Remove STORE withholding and duplicate external delivery evidence. A producer
  publication/stock revision already wakes actual consumers; keep that path.
- Cultivation: PersistentCultivation owns the visit, equipment, cells, labour,
  effects, deposit and release. Keep its ordinary decision path and typed batch
  inputs. Remove external ProcessGrant/WAIT/coordinator and pending-actor mask.
  In-flight effects and custody settle through their existing owners.
- Recovery: the removed grants are ephemeral and adapter files are external
  projections. Canonical station/household/field codecs are unchanged. Recover
  retained jobs through ordinary owner behavior, preserving this prepared world.
- Operations: retire worker/protocol module, bridge adapters and pilot-only
  tests/docs; remove Temporal from pack checkpoint capture/restore/start/stop.
  Stop the exact dedicated worker/server/UI/Postgres; retain the predecessor
  checkpoint and volumes. Current checkpoint covers Minecraft + owner DB only.
- Verification: existing field/production/logistics/meal boundary checks, focused
  owner compilation and packaged artifact; native production/field continuation
  with no bridge present and a compatible joint restart. This does not establish
  renewable regional balance or repeatable trade; those remain a separate task.

Source retirement is implemented. The packaged JAR contains no Temporal classes.
Focused checks:87passed,1journal-dependent test skipped;1unchanged failure in
StationSupplyOrderTest.standbyFuelNeedsAnArrivedCourierForTheCurrentOrder:69
expects cross-step incoming0, but unchanged SettlementProductionPlanning.incoming
counts4matching units at the same destination. That calculation and fixture are
outside this removal; no whole-suite-green claim. Three pack checkpoint tests
pass;182indexed pack files validate. Native retirement is delivered from game source df3001b4d and pack a19b542.
The same world ffa834ca-fa5e-4f4c-bd2a-7e4afed561ad / owner database
pm_main_provisions_20261201 was preserved. No resources or worker assignments
were supplied. The predecessor joint checkpoint is retained; retired Temporal
adapter files/configuration and compose bytes are diagnostic evidence only.

Functional100TPS observation358770–368531: former pilot home4 applied69harvests
and53plantings; region produced2bread. This is progress evidence, not throughput
or renewable food acceptance.20TPS was restored. A subsequent normal joint
save/restart, with no Temporal service/DB component, recovered330of330residents
with0failures. Ordinary20TPS observation369735–371511 applied20harvests and
18plantings inhome4 and produced1newbread regionally. Ports7233/8096/8097 remained
unbound throughout both checks. The ordinary server remains running at20TPS.
Evidence: ignored build/temporal-retirement-20261201/{deployment,after-restart,
native-result,restart-result}.json and field event exports. All task observers
and captures are stopped. Remaining low food throughput/supply and the
unchanged incoming-accounting test failure are not resolved by this retirement.

The requested retirement is complete. Stop for user instructions; do not
continue the broader economic-stability investigation automatically.
