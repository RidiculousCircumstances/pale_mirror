# PRV cleanup — 15 December 2026

Source baseline301f770717076054445560d4e56b67420baf44d4; result
ca0217f92f440bdacebd2bddf833e705c76f5436. Original matrix152fdf38e is unchanged.
PRV-01/03/04/05 implemented as one connected deletion series.

## Decision and scope

Removed25 audited private methods plus the newly orphaned
FrontierV3GrayboxCursorGameTests.target(PhysicalDeltaSemanticTargetKind,String).
No callers were transferred because none exist. Removed two whole orphan
production classes FrontierV3CombatDecisions and FrontierV3WorksiteCustodyIndex,
their exclusively internal test classes, DecisionEpoch record and six cache/
cursor/limit fields. Actual worksite SPI owners remain registered.

24 files changed,420 lines deleted,0 added:288 production Java lines and132
test lines. Four files removed:two production classes and two test classes.
Including nested declarations, six production named types removed.
No additional abstraction, timer, polling, compatibility shim or test added.

PRV-04 originally asked to retain the primitive classes. Current consumer proof
corrects that premise: the only production constructor of CombatDecisions was
inside the unreachable decisions method; both custody indexes were accessed
only by the two unreachable custody methods. Their tests constructed these
helpers in isolation. Keeping them would leave an unused mechanism. User's
authorization permits implementing research conclusions and deleting confirmed
legacy without a further approval checkpoint.

## Active owners and lifecycle retained

Combat: FrontierV3OwnedGuard prepares through ResidentEnvironment and
ResidentCalculations into Pekko realtime; validates duty, actuation/revisions
and sends PersistentCombat.Prepare. Removed inbox/cursor code was outside this
chain. GuardPatrolProcess.Preparation still throws CpuYield in active work,
and the active handler remains; only unused take() was removed.

Worksites: registry OWNERS retains both extraction and forestry implementations,
their declarations/currentRegions/point/current/initialSource/committedEffect/
effectResumption. Removed indexes allocated only local collections. Their
ImmutableInputView/ThreadLocal scopes had no active registration or external
resource requiring lifecycle transfer.

The active MeleeStrike trace, native-input execute overloads with seven/eight
arguments and active projection compile overloads remain. PRV-03 GameTest entry
annotations and public entry signatures unchanged; pilot compiled.

## Evidence and checks

Retained under implementation build/architecture-audit/:
- prv-bytecode-before.json:11308 classfiles, exact descriptors and private flags;
  no Methodref/InterfaceMethodref to any of25 targets, including constant-pool
  bootstrap targets. Independent javap descriptors retained.
- prv-dynamic-source.txt: no applicable reflection/Mixin/resource entry found.
  Exact-name source/pilot/tools/resources/hidden-file checks found no other
  consumer of the orphan helper family.
- prv-addon-hashes.txt: all28 installed addon hashes match original retained
  addon inventory; unchanged static addon reference analysis reused.
- prv-extra-target-proof.txt: recompiled references to target(...) absent after
  removing its only three callers.
- prv-bytecode-after.json:11387 compiled classes checked; all25 exact declarations
  and references absent; removed helper classfiles absent from packaged JAR.
- prv-game-entries-before.json/after.json: identical.
- prv-series-checks.log:98 distinct selected tests,97 pass/1 baseline failure.
  Domain projection14, architecture10, NeoForge73 pass; selected initial-settlement
  versus stable-baseline projection case fails.
- prv-baseline-projection.log and both retained frontier XML result directories:
  restored ten PRV-01 production files from301f77071, ran same projection case,
  restored WIP in finally. Exact failure message and line42 identical.
  First discrepancy at(383,65,327), structure:12-workshop. Existing geometry/
  projection mismatch remains unresolved, should be investigated with GEO-02.
  Its cause is unknown. No assertion changed or test deleted to hide it.
- prv-series-package.log: compile main/test/pilot and jar/verifyPackagedJar PASS.
  No full-suite or product-acceptance claim.
- Unchanged native kernel reused, SHA256
  c3b8d3d1bde78133bdd7d05a80cd06c626f82ecaaa004df302b4157205995928.
  Fresh Rust build not claimed. Free capacity197GiB before staging.

Read-only reviewer /root/eco_independent_review supported the caller/lifecycle
analysis and coherent removal of the orphan helper/test bundle. Main performed
all edits, checks and final decisions.

## Audited method decisions

| ID | Task | Removed private method |
|---|---|---|
| P001 | PRV-01 | ReferenceGrayboxProjection.wholeBioforms(DILio/farfrontier/palemirror/frontier/reference/ReferenceBioformKind;)I |
| P002 | PRV-01 | FrontierGrayboxPlan.compile(Lio/farfrontier/palemirror/frontier/v3/model/FrontierWorldState;ZZ)Lio/farfrontier/palemirror/frontier/v3/model/FrontierGrayboxPlan; |
| P003 | PRV-01 | FrontierReadabilityPlan.contamination(Lio/farfrontier/palemirror/frontier/v3/model/FrontierWorldState;)Ljava/util/Map; |
| P004 | PRV-01 | FrontierSceneLeaseStateSupport.copy(Lio/farfrontier/palemirror/frontier/v3/model/FrontierWorldState;Ljava/util/Map;Ljava/util/Map;Ljava/util/Map;Lio/farfrontier/palemirror/frontier/v3/model/StrategicPlanState;)Lio/farfrontier/palemirror/frontier/v3/model/FrontierWorldState; |
| P005 | PRV-01 | GoodsResourceValuation.assess(Lio/farfrontier/palemirror/frontier/v3/model/FrontierWorldState;Lio/farfrontier/palemirror/frontier/v3/model/GoodsParticipant;)Ljava/util/Map; |
| P006 | PRV-01 | RoutePatrol.revision(Ljava/util/List;)J |
| P010 | PRV-01 | FrontierWorldPhysicalObservationProcess.expectedDestination(Lio/farfrontier/palemirror/frontier/v3/model/CustodyAccount;Lio/farfrontier/palemirror/frontier/v3/model/FungibleResourceHandoffObserved;)Lio/farfrontier/palemirror/frontier/v3/model/CustodyAccount; |
| P011 | PRV-01 | GuardPatrolProcess$Preparation.take()V |
| P012 | PRV-01 | HiveTerritoryPerceptionProcess.isOperational(Lio/farfrontier/palemirror/frontier/v3/model/HiveOrgan;Ljava/util/Map;)Z |
| P013 | PRV-01 | StrategicObjectiveProcess.objective(Lio/farfrontier/palemirror/frontier/v3/model/FrontierWorldState;Lio/farfrontier/palemirror/frontier/v3/api/SubjectId;Lio/farfrontier/palemirror/frontier/v3/model/StrategicOperationProposal;I)Lio/farfrontier/palemirror/frontier/v3/model/StrategicObjective; |
| P014 | PRV-03 | FrontierV3ClinicalGameTests.person(Lnet/minecraft/gametest/framework/GameTestHelper;I)Lnet/minecraft/world/entity/npc/Villager; |
| P015 | PRV-03 | FrontierV3ClinicalGameTests.tend(Lnet/minecraft/world/entity/npc/Villager;Lnet/minecraft/world/entity/npc/Villager;)Lio/farfrontier/palemirror/frontier/v3/model/clinical/ClinicalTend; |
| P017 | PRV-04 | FrontierV3CombatExecutor.decisions(Lnet/minecraft/server/level/ServerLevel;Ljava/lang/Object;)Lio/farfrontier/palemirror/internal/frontier/v3/FrontierV3CombatDecisions; |
| P018 | PRV-05 | FrontierV3CombatExecutor.trace(Lio/farfrontier/palemirror/frontier/v3/model/combat/CombatOrder;Ljava/lang/String;Ljava/lang/Object;)V |
| P019 | PRV-05 | FrontierV3ControlledMobMotion.horizontalDistance(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)D |
| P020 | PRV-04 | FrontierV3ExtractionWorksiteOwner.custody(Lio/farfrontier/palemirror/frontier/v3/model/FrontierWorldState;)Lio/farfrontier/palemirror/internal/frontier/v3/FrontierV3WorksiteCustodyIndex$Selection; |
| P021 | PRV-05 | FrontierV3ForestryWorksiteOwner.cells(Lio/farfrontier/palemirror/frontier/v3/model/forestry/ForestTree;)Ljava/util/List; |
| P022 | PRV-04 | FrontierV3ForestryWorksiteOwner.custody(Lio/farfrontier/palemirror/frontier/v3/model/FrontierWorldState;)Lio/farfrontier/palemirror/internal/frontier/v3/FrontierV3WorksiteCustodyIndex$Selection; |
| P023 | PRV-03 | FrontierV3GrayboxCursorGameTests.cell(IIILjava/lang/String;)Lio/farfrontier/palemirror/frontier/v3/model/GrayboxCell; |
| P024 | PRV-03 | FrontierV3GrayboxCursorGameTests.routeFoundation(Lnet/minecraft/core/BlockPos;)Lio/farfrontier/palemirror/frontier/v3/model/GrayboxCell; |
| P025 | PRV-03 | FrontierV3GrayboxCursorGameTests.routeSurface(Lnet/minecraft/core/BlockPos;)Lio/farfrontier/palemirror/frontier/v3/model/GrayboxCell; |
| P029 | PRV-05 | FrontierV3PlayerNativeInputs.execute(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/InteractionHand;Ljava/util/List;Ljava/util/function/Supplier;Ljava/lang/Object;)Ljava/lang/Object; |
| P030 | PRV-05 | FrontierV3ResourceSiteLedger.mutationAddress(Lio/farfrontier/palemirror/frontier/v3/model/CellMutationKey;)Ljava/lang/String; |
| P032 | PRV-03 | FrontierV3SoilPreparationGameTests.fieldCell(JLnet/minecraft/core/BlockPos;)Lio/farfrontier/palemirror/frontier/v3/model/ResourceFieldLayout$Cell; |
| P033 | PRV-03 | FrontierV3TestPilotClient.approach(Lnet/minecraft/client/Minecraft;Lnet/minecraft/world/phys/Vec3;D)Z |

## Delivery

Artifact SHA512
cc61d6dc06223012fe5e43b74830fe3390379ebd6f2ebdae78e5ae363e328aea39f0e36eb6a867d4db0b2e7339fc7ebf9f1b17b74137afdd6e0dd7f7fcf84e96.
Preflight passed on clean source and pack tracked state. Pack publication validated
183 index entries. Native RCON stop confirmed all dimensions saved before install.
Installed through pack shared hosted-artifact installer, compatible clean resume
from previous game SHA25607587e629e295207f1af6988c6469690607c9c5c61a2d50316cfc13a562299b1.
Fresh deployment verification PASS, notBefore1797340587,
MainPID1332415, Java process resolved by deployment checker, port25565.
Game SHA2561003e3e0fc424e6fa49d9418b7143331e5f6f0120923b3bedd92d957e3677d02.
Process c68f10d2-1da7-45ce-936c-a724a687bfd5, worldInstance
3b6f6706-4880-47a0-be14-44ab30f5b3d1, same natural-causal-handoff-seed140-20261214
and DB pm_main_causal_handoff_20261214. Fresh RCON REGISTERED at316542:
330 residents recovered,failed0/conflicted0,12 security owners recovered/failed0.
Proof prv-series-deployment-verify.log and prv-series-runtime-status.json.
No SSH, push, world reset or config edit. Source and pack tracked clean;
pack's preexisting .f0v-baseline and governance unrelated WIP preserved.
