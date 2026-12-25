# Ordinary settlement self-supply cut (2026-11-17)

Scope: existing raw-resource -> fuel/smelting -> productive equipment -> renewed
resource work; restore existing tool-repair recipes. Hive and scheduler replacement
remain excluded. Independent owners, neutral shared body/equipment/stock/navigation
ports and paired world/PostgreSQL checkpoints remain the single runtime. No legacy
fallback, new global planner, artificial production order or resource injection.

## Observed ordinary basis

Packaged product2e73, MAIN natural-resident-economy-seed140-20261117, seed140,
namespace d97fb7af-159f-4ca9-96e5-b9f36dd86816. Unarranged initial capital/resources
from ordinary genesis; no pilot fixture or inventory adjustment. Activity trace
037a5ed8-3ec0-4b00-a633-058cc9884e92, 82419 events/zero producer errors; statesTruncated=true so not a complete capture, retained under
build/self-supply-20261117. Accelerated COLD26308..194690 at500TPS; restored20TPS.
This is lifecycle evidence, not normal-time throughput or visual acceptance.
Native wheat/log/coal/dirt/cobble work occurred; no new equipment or iron extraction
was observed. Final stock: bread1, wheat136, spruce11, sticks4, cobble1, rawiron0,
ingots0. Some wheat is carried/at station. Source admissions2; source2 has a retained
preparation face. This bounded window alone does not establish a permanent mining
stall or the cause of every delay. Graceful MAIN stop and frozen8root rehash PASS
in immutable-exit.json before edits. Paired checkpoint retained by service hook.

## Audited connected dependency map

1. `FrontierV3OwnedManufacturing.Input` composes food, field/forest/mining equipment
   and raw shortfalls. `OwnedProductionDemand` uses existing supply valuation and
   chain allocator. Do not create a second recipe/dependency solver.
2. `FrontierV3ResidentStaffing`, `FrontierV3OwnedMining{,Work,Sources}` and forestry
   turn these shortfalls into independent work. Preserve explicit retained source,
   known approach, worker grant and equipment custody across interruption.
3. `FrontierV3OwnedProductionPlanning.Planning.advance/operation/job` currently
   discards `Request.batches`: material allocation, fuel preparation, operation and
   output transport all hard-code one batch. Thus ordinary bread repeatedly pays
   the whole transport/clearance cycle. Fix all four boundaries coherently, retain
   bounded input/output and individual-equipment identity. Use current actual
   inputs/fuel and one-source pickup limits; do not count future cargo as ready.
4. `ProductionStationClock` already scales paid work by operation.inputQuantity;
   `ProductionFuelPolicy` already measures retained batch work. Initial fuel
   preparation must receive the chosen batch too. No change to per-item recipe,
   work or nutritional balance is authorized by this fix.
5. Repair is explicitly excluded by OwnedProductionDemand and ResidentEconomy
   registration; graph marks repair recipes NOT_CONNECTED. Reuse existing pure
   `ProductionOperation.RepairInput`, `ProductionIndividualResult`, recipe/work
   and valuation semantics. Existing independent `StationStockUse.Manufacture`,
   `ProductionStationReview`, `PersistentProductionStation`, station native effect,
   exact-equipment owner/codec, ExactEquipmentRules Drools ingress and household producer/job currently lack the
   corresponding same-item repair continuation. Target transport goes through
   neutral equipment ports, maintenance work belongs to production. Retain exact
   target/title/condition/claim, consumed materials, work, resulting condition and
   ordinary return; no new item birth and no coupling to security/forestry owner.
6. Update affected codecs/closed dispatches and advisory economy graph together;
   old worlds are not supported. Checks cover real boundary counterexamples;
   native verification follows only after coherent implementation.

Next: verify connected native renewal on the changed fresh geographic candidate.
Broader trade/clinical/population/roads and complete migration remain separate.

## Connected source, native verification still pending

The production adapter now retains requested bounded batches through material
allocation, initial fuel, operation work and output custody. Inputs remain3wheat
perbread; paid work scales with each batch. One-source pickup bounds prevent a
large aggregate warehouse balance from becoming an impossible single pickup.

Repair reuses the same household worker, material trips, station work and exact
transport. A `EquipmentMaintenance.Prepared` tail in existing exact-owner state
fences the maintenance-slot preimage while station stock effect settles. Applied
adopts the transformed same-ID result; a positive nativeUNUSED or station cancel
can clear that fence without restoration. No second state field, actor, scheduler
or WAL. The old stored claim closes before a new OUTPUT claim. The producer
retains transformed repair output so a faster consumer cannot strand it after
station release. Generic production ports now describe exact maintenance too;
resource receiving/pickup and FungibleStation still reject that exact-only slot.

Component checks: repair-check4.log passed main/pilot compile, style/architecture,
OwnedProductionDemandTest7, ProductionStationOwnerTest11, FrontierArchitectureTest10.
These include actual inputs/fuel/bounds, unavailable/borrowed target, no debit
without marker, same-ID restoration/snapshot/no double restore, positive UNUSED
cancellation/no timeout permission, and retained household repair target/port.
They do not establish native self-supply. Full unchanged historical guardrails
still have the known deleted SceneExecutor reference debt; not rerun or waived.

The explicit pilot-only self_supply_input basis keeps ordinary starter bread,
removes existing nonbread material stocks and wears existing supplier tools
(axes32/picks24/shovels32 remaining). No material/replacement/job is supplied.
This creates finite capital pressure, not a normal-life balance benchmark; native
resource provenance and subsequent work must still demonstrate actual progress.
Ordinary MAIN does not enable this flag, and pilot classes stay out of the JAR.

## R63 native discriminator and connected correction

Fresh seed140/worldself-supply-r63-natural-seed140-20261117/DBpm_self_supply_r63_20261117/namespace509fb5e5-a331-40aa-b88f-7b77d9012879. No materials/replacement tools/jobs added; retained complete short captures in build/self-supply-r63-20261117/stages. Actual rawironlot:mineral-mining-work-settlement-1-10 became ingotlot:production-resident-1-27-21. Bread batches5/9/10 confirmed3wheat per bread. Three manufactured stonehoes subsequently accumulated actual COLD field work/wear. This is causal chain evidence, not stability/HOT/normal-life balance.

At04:01:13UTC a maintenance-target Reserve refusal hit the old output-only retry transition: WORK with outstanding material trips, violating the retained cursor. ExactEquipmentGenesis lacked household PRODUCTION permission although StationEquipmentOrigin already supplied it. Add the same declared household uses to genesis; rejected target pickup resets TO_SOURCE while output retry retains WORK. Existing repair demand test now uses actual genesis admission rather than a manually permissive exact state; one counterexample checks refused target pickup with an outstanding material trip. Focused demand7/station12/architecture10/main+pilot/style/jar/package PASS28s in repair-target-rejection-check.log.

R63 native dimensions saved, operation quiescedpending0, JVM exited, eight frozen roots unchanged. Failed participant prevented a completed paired checkpoint receipt; after-stop capture correctly rejected this world. Native/DB retained unchanged for diagnosis. No restart of that failed basis. R64 uses a fresh world/database.

## R64 completed-work discriminator

Fresh seed140/worldself-supply-r64-natural-seed140-20261117/DBpm_self_supply_r64_20261117/namespace1b23ae6e-c15f-473a-b394-4245ab87add9.15COLDdays without participant crash, rawiron smelting/newhoes observed; not a stability pass: after15days a bounded second-town capture found repair retained inWORK. Graceful stop04:18:31UTC/quiescedpending0/JVM0/8frozenrootsunchanged; paired capturestop-1794889111-fbc030ba PASS.

Read-only decoded household/station snapshots in build/self-supply-r64-20261117 show both station work clocks complete160000/160000 and household EquipmentMaintenance.Prepared pending, while exact targets remain SETTLED/unmodified. Static ExactEquipmentRules audit proves no Drools admission for any maintenance variant; model-only tests bypassed that real ingress. Add explicit Prepared/Applied/Cancelled rules and shared currentOutcome predicate, refuse unrelated operations during a marker. New actual Drools test covers stale prepare, matching outcomes, withheld release and late cancellation. Frontier station12+architecture10 PASS with compile/style/jar/package; actual rule suite3 PASS9s after correcting an invalid test socket. No live JVM remains during correction. R65 is a fresh-world verification, not a restart of R64 on changed code.

## R65 connected native result

Product9560aca78/freshworldself-supply-r65-natural-seed140-20261117/DBpm_self_supply_r65_20261117/namespace4fc78d21-4c88-4ce5-ae48-89a74c5f6b46. Explicit existing-capital pressure only; no added materials, replacement tools or forced jobs.12short COLD captures cover103..301480 accelerated ticks with gaps during rotation;116624events, no sequence gaps/data loss/producer errors within captures, no state truncation. They do NOT form a continuously recorded whole run.

`build/self-supply-r65-20261117/self-supply-evidence.json` binds rawironlot:mineral-mining-work-settlement-1-11 -> ironingotlot:production-resident-1-15-31 -> repair_iron_axe operationproduction:owned-resident-1-15-47. One ingot consumed; same item:bootstrap-forestry-axe-settlement-1-0 changed damage246->121. Its unreserved depot return04:31:05.686 precedes renewed forestry at04:31:23.123;7actual wear/effect pairs retained. No new equipment owner is born by repair.

HOTbf14b4a9-de21-408b-b228-01f104d13a60:400FULL/256core columns,37tracked bodies.20TPSrealFrom04:32:04.753. Newly manufactured stonehoe lot:production-resident-1-27-23 was taken byresident:1-10/field-work:settlement-1-66, SETTLEDdamage73->74at04:33:14.072, nativeHOT HARVESTED OWNER_APPLIED at.075. This proves HOT use of manufactured tools; the repaired axe's subsequent work above was COLD. Final capture4d429cb1-8787-4606-a15f-c807c1a2e66a is complete2422events/0errors/0conflicts/0truncation. Operator stop acknowledged STOPPED/heldTickets0/remainingBodies0. Native dimensions saved/quiescedpending0/JVM0/8frozenrootsunchanged; pairedcapturestop-1794890030-67a2b10d PASS. `hot-result.json`, final hot-stages and immutable-exit.json retain exact evidence. No graphics, sustained20TPSscale, normal-life balance, all native repair interactions or whole-migration acceptance is claimed.

### Diagnostic correction after R65

Seven COLD summaries were incomplete solely because new station events used one station ID as every effect key: distinct recipes/fuel burns collided in the report. Retained raw operation/output/input IDs support the specific positive chain above; do not use those summaries as zero-conflict aggregates or negative evidence. Resource trace references now use exact production operation ID or fuel machine revision. Real repeated delivery remains the same key. Actual writer/report counterexample (two station burns plus one replay) and existing trace cases5 PASS10s with compile/style/architecture/jar/package; underlying production is unchanged, so the dependent native lifecycle evidence is reused. HOT final capture above contains no such collision.

Scoped mechanisms are connected and natively exercised as stated. Ordinary packaged MAIN deployment uses fresh world/database with ordinary capital and no pilot input; its exact process/checkpoint/deployment receipt is retained under build/main-self-supply-20261117. Production balance and broader migration remain separate work.
