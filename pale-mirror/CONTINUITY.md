# Pale Mirror continuity

Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## Assignment / authority

Autonomous connected economy across twelve geographic settlements: wood/fuel/grain
→ baking → actual eating → recurring balance, ultimately trade. No gifts/forced
jobs for this claim. Latest user requested detailed economy migration plan, explicit goal and implementation.
Goal created1797093220 and resumed1797093781: active full economy/causality migration.
Plan: docs/economy-causality-migration.md. M0 map done; M1 common cultivation workload
is first implementation cut. Hive is a future reuse consumer, currently excluded.
Prior goal turn progressed by exposing concrete caller/representation differences,
but wrote no plan/code before user pause; current turn now wrote the detailed plan. No push authority. Main implements; only read-only
adviser /root/db_retention_review permitted, currently completed. Canonical AGENTS,
protocol, server/release skills and Serena manual read; retain unchanged context.

## Implementation stage and current source

HEAD419f62c8a1f4cdef9b4ec0b059f9d3ffa218f30d;
tree1928857b872cae9cc7d5262b00a79fd372c8c670, source clean. Index current/Java
usable, seven nonJava partial/zero unusable. Four generic wooden tool repairs
(hoe/axe/pick/shovel): one admitted plank restores29 durability through existing
exact-target maintenance. Funding rows now prefer a complete available material
mix, fixing absent cheap reference/acacia selected despite actual spruce.

Causal map [tool-renewal](docs/analysis/tool-renewal-20261212.md); ignored proof
build/tool-renewal-20261212/. Four real natural-catalog regressions failed without
recipes and again with recipes alone due unfunded material mismatch. Both fixes
pass; 109 connected/architecture checks pass; scoped NeoForge jar/verify pass.
Existing economic selection retains repair/manufacture/purchase tradeoffs. Useful
wear deficit can trigger renewal despite enough current tools. No stealing occupied
field/mining loans, no mandatory repair priority/new manager.

Adviser confirms connected exact servicing path. Remaining completeness limitation:
one frozen material row/recipe can underuse a mixed material pool until refresh;
finite shared stock still prevents double spending. No live blocker established.

## Actual deployed runtime

far-frontier-v3-live.service, /home/rd/far-frontier-server.
World natural-tool-service-seed140-20261212; DB pm_main_tool_service_20261212;
namespace684adae0-3a16-4f6f-b0fc-cd11b6c1142b;
process7be02772-7f4c-4edc-be94-cf3c6020e7c3. REGISTERED330/recovered330/failed0/
bodyconflicts0. Java22/RustABI6/GenZGC12GiB/MemoryMax20GiB; schema370/checkpoint7/
ExtractionCodec6. Pack tracked clean; original untracked.f0v-baseline preserved.

Artifact SHA25628d544f1f6e3abc9a1dd9872a6e3e5f6f6e1b3a17f0a084288b3fb951dae4b1d;
SHA512 in fresh-deployment.json. Installed/published/verified via pack scripts.
Sameworld startup first failed: applied natural genesis retains content fingerprint,
so changed r43 recipes reject old manifest. NOT a cache; no rewriting/deleting
manifest or bypass. Fresh geographic seed140/twelve settlements used schema-only
DB and copied datapacks only, no canonical owner/inventory/food imports. Initial
joint checkpoint stop-1797090659-8f3f1e27 saved/resumed, normal player access restored.
Deploy session21260 collected exit0. New images root
/home/rd/proj/pale-mirror-work/main-tool-service-checkpoints-20261212.
Previous world natural-project-cut-seed140-20261212/DB pm_main_project_cut_20261212
retained for evidence; namespace4f8b66e5-9fa0-4467-93d8-04c4f3001cbe is superseded.

## Native servicing result / user's new hunger observation

All task command sessions collected; no active observer/trace/HOT/force,20TPS.
First traceb13c1ab0-b6b8-4269-b6b9-31cc41d4c5c0,4887..64102: hoes naturally wear
59→2/4/7; stone replacement manufactured in advance. Next-shift25663 ended early
on item35 inspection error (trace dab734f1-ac57-43ca-b303-7cf7dd6ef77e saved/20restored).
Mossbrook old hoes reach1 and ordinary new wooden hoes35/54 manufactured. Do NOT
call these repairs. Manufacture can economically beat repair (58vs29 usefulwear,
both160work); actual comparative prices not captured. Adviser confirms no further
substantive source servicing defect; two natural repairs not mandatory policy.

Actual native repair→productive successor then found in Northwatch: graph-1 in
build/food-startup-20261212 at81902 publishes original tool1-0 remaining1 and forge
repair of sameID transformed/complete81899. repair-follow-up-1 in tool-renewal at
86074 shows SAME item remaining28 in farmer1-34 custody under cultivation. Repair
restores29: postrepair30 is inferred, current28 is observed. Independent owner
publications, not atomic timing. One actual productive repair established, no gifts/
forced jobs. Dawnbridge3/Ashcross5 repair supplies selected, not yet proved complete.

Known diagnostic limitation (not fixed in this slice): item inspect of a reserved
ProductionPort tool can throw because Gson lacks OptionalInt adapter for nested
ProductionStationSpec slots. Not evidence that execution stopped. Current fields:
status.worldTick; condition.maximumDamage; custody.actorId (no kind). Earlier
short method failure on misnamed fields retained as method-field-failure-*.

Latest user: “и голодных стало328”. Main acknowledged this is not working food
balance, fresh reset invalidates old-world comparison. Full current interval
56802..80802 (requeried)334wheat extraction/195used/65bread output/69consumed,
need~660bread/day. Earlier clipped80687cut331/64 is NOT full day. At81902..81917
fields4367ABSENT/1405GROWING/221MATURE (5993total). Northwatch's0jobs/unusablehoes
is a cut immediately at repair completion; productive successor later confirmed.
Evidence build/food-startup-20261212; map tool-renewal section. No food sustainability
claim. Next: determine slow equipped field capacity deployment AND underuse of
harvested grain from actual plan/stock/staffing/attendance/supply conditions. Source
mapping begun: FrontierV3OwnedManufacturing.Input.prepare reads OwnedFieldEquipmentDemand
and current real-tool FieldSupplyCapacity; staffing separately computes workload via
FieldWorkDemand.staffing. Future capital/supply bottleneck is a candidate, not a
proved root. Do not arbitrarily force repairs/worker numbers/field expansion.

## Broader economy: retained evidence and limits

[Connected map](docs/analysis/economy-steady-20261212.md) owns prior causal history.
019c fixes C2ME completed FULL downgrade ownership stall across stock/fields/forest/
mining with exact-wrapper weak marker and write fence. Do not add HOT refreeze:
existing pending projection orders it; an extra freeze can deadlock actual effect.
Native two HOT/COLD cycles retained exact inventory while holder remained. cea4
retains handoff after observer cancellation through existing completion boundary.

Inherited a17 net immediate food demand drives harvest urgency, retaining local
resow/claims/recipe authority. 412eb typed URGENT/SUPPLY/COMPLETE checkpoint prevents
due-only URGENT erasing a continuable unexpired positive recipe allowance; ordinary
supply/full comparison still replaces. 251e observes partial bind refund before
guard. Component regressions pass; last42 native URGENT continuations had no
DEFERRED/new-choice transition, so do not claim native exercise of retention guard.
Valid unbacked remainder can delay urgency until comparison/expiry; no live example
proven. Existing ordinary new-hoe replenishment observed, not this repair proof.

Old namespace full24000tick interval:1419wheat/1173used/391bread/396meals versus
~667bread daily need; 55snapshot_skipped gaps retained. Not controlled causal
comparison, not stable balance/trade. New world reset invalidates comparison with
those hungry counts. After servicing proof continue actual recurring productive
flow and distinguish delivery/choice stalls from real capacity. Whole goal ETA
unknown until next limiting flow. Last substantive report16:16UTC:one actual wooden repair/productive successor confirmed;
user328hungry observed, full-day current insufficiency quantified. Whole food balance ETA
unknown until production deployment/underuse causes are discriminated; no long wait queued.

## Tools / capacity

RCON helper build/hunger-live-20261127/observe.py requires implementation cwd;
redirect save.__globals__[evidence] to current proof. One trace at a time; shared
exporter sequential. observedTools cap32 may truncate: absence is not nonexistence.
Admin latest publication differs from requested interval; requery SAME interval
following collector lag. ModLens keypath stale; local engine source/C2ME bytecode
used where necessary. Disk~84GiB free/floor64; RAMavailable~23GiB/swapfull8.
Leave unrelated services alone. All deployment sessions collected; no task-owned observers or running adviser.
