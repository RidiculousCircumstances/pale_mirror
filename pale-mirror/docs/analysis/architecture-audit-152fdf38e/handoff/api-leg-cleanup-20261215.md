# API / legacy cleanup — 15 December 2026

Base ca0217f92f440bdacebd2bddf833e705c76f5436; source result
43bb27fbbc88a670bbfccdccfd3ee16efc9d27af. Original audit matrix152fdf38e unchanged.
API-01,LEG-01,LEG-02 have decisions for all24 original IDs:
23 REMOVE and1 KEEP. See [per-finding decisions](api-leg-dispositions.tsv).

## Result and boundary

25 production Java files/types deleted:23 audited types plus
FrontierV3ExplosionExecutionScope and FrontierV3BlockBreakProgress, whose only
consumers were the removed bomber/player-disposition paths. The PlayerActionMixin
keeps its real destroyBlock wrapper/player/level shadows; only the unused mining
observer method/interface/four shadows removed.25 top-level declarations and
44 packaged classfiles removed. Java diff1added/1091deleted, net1090lines removed.
No test changed, added or deleted. Source contract corrected too; total source
commit27files,8added/1096deleted.

frontier.v3.api.FrontierProjection retained with33 compiled test/fixture
consumers. Adapter api.FrontierProjection is a separate active VisualProvider/
Visuals contract and was not deleted. Experimental ObservationPublisher and
SemanticLayer have no exposed consumer or registration in the checked pack;
stable API package root does not require perpetuating every unused type.
No concrete external compatibility obligation found. User explicitly rejects
hypothetical compatibility retention and authorizes implementation of research
conclusions; card text requesting a separate assignment is superseded.

TransportAnchor had no codec or consumer. Current TransportMission/UnitGroup
retain SurfaceAnchor rendezvous/journey stations; resource owners retain custody,
actor owners retain BodyPosition. Canonical docs/frontier-v3-contract.md and its
source copy corrected together; support-to-feet semantics and exact admission
are preserved. No public wire tag, codec, schema, journal or resource owner removed.

## Causal and historical proof

Most old native wrappers lost their callers in fdf1deca4, the transition from
global runtime/scene executor to persistent resident owners. Existing active
native lifecycle is ServerLifecycle -> PersistentHosts, with owner preparation,
ordered acknowledgements, physical operation metadata and joint stop/recovery.
Frozen v2 SourceGrayboxRuntime remains independently available as before;
the orphan FrontierRuntime was not its entry point.

Actor residence/store/preparation cancellation and BodyStoredRecovery are in
ResidentBodies:284-311; exact fatality/resource evidence at447+. ActorBodyController
and OwnedResourceExecutor.currentSavedDeparture retain physical epoch/residence
generation/current receipt proof. Native resource operations retain exact
participants, outcome recovery and owner confirmation/closure. Exact player
menu moves retain their equipment owner, current source/item/menu incarnation,
whole native pre/postimages and fail-closed admission; quantity moves likewise
use PlayerStockMenu/ResourceStockNativeEffect. Player block destruction stays
wrapped before vanilla through PlayerNativeInputs and ManagedBlockWrites.
Thus deleting old phase-based pickup/ambient/scene helpers does not delete
the current ownership or interrupted-operation recovery.

287ead65b explicitly followed resident-fork steering and removed hive genesis
and the last actor-slot caller; current bootstrap uses Hive.absent. Bomber TNT
producer and explosion callback were already removedfdf1deca4. No active entity
registration or stored callback is defined by the removed helper. This is
dead-path removal, NOT proof that former hive/scene gameplay is implemented or
equivalent to the current resident chain. Broader unsupported features are not
silently restored or declared accepted.

Read-only reviewer /root/eco_independent_review found no substantive objection
to23 audited removals and identified the same TransportAnchor documentation fix.
Main reviewed additional two orphan types; no agent edits/tests/runtime operations.

## Verification

Implementation build/architecture-audit/ retains:
- api-leg-targets.json,api-leg-history.txt: exact paths/FQCNs and bounded git -S
  caller history. No history hit for several types from initial monorepo import
  is treated as current consumer proof by itself.
- api-leg-bytecode-before.json: all23 targets have zero consumers across compiled
  main/test/testFixtures/pilot/Visuals; retained v3Projection has33.
  All28 installed addon hashes match retained original inventory and zero target
  FQCN strings occur in their class/resource entries. Main and available Visuals
  sources searched too.
- api-leg-pack-visuals-proof.json: zero pack script/config references and zero
  exact target FQCN references in installed Visuals JAR.
- api-leg-bytecode-after.json:11343 compiled classes, no deleted-type references,
  all44 removed classfiles absent from package; retained v3Projection present.
- api-leg-checks.log: domain/frontier test compilation, main/pilot compilation PASS;
  selected existing owner checks6/6 PASS: departure recovery1, ground address1,
  exact hand evidence1, ResourceStockNativeRules3. No deletion-only tests added.
- api-leg-package.log: jar and verifyPackagedJar PASS.
- git diff --check PASS. Native kernel unchanged SHA256
  c3b8d3d1bde78133bdd7d05a80cd06c626f82ecaaa004df302b4157205995928,
  excluded Cargo rebuild; no fresh Rust claim.
- Codebase Memory binding correct but graph stale/partial; used only navigation
  hints, never absence proof. Serena confirmed exact symbols; one API interface
  returned empty despite existing source, independently read. Safe-delete was
  not used because LSP import is insufficient as sole reference evidence.

Current focused checks are green. The prior initial/stable projection discrepancy
at383,65,327 remains open for GEO-02, unchanged and not rerun here. General
guardrails retain known line-width/file-size failures. No full-suite, native
gameplay equivalence, performance or product-acceptance claim.

## Delivery

Artifact SHA2569d668e6df57e15c664b79a65d0c6c24cafd01cb5d03387d5872737094b905cf8,
SHA5121b3ae014db601532212acd3f04eabc817316dc42a013ff1bb43a9ff0d3b67d8b8474e0d5017f8c3464e71f4f49892403f2e456ba7f3883a9f6c495d38aae395f.
Pack preflight and publication performed before native RCON stop. Installed through
pack-owned hosted-artifact installer, compatible clean resume from prior
SHA2561003e3e0fc424e6fa49d9418b7143331e5f6f0120923b3bedd92d957e3677d02.
Fresh deploy verification PASS,notBefore1797341108,service MainPID1378454,
Java1378479,port25565. Process d862aed7-da9e-4291-a6e6-cfe5bd1643ba;
worldInstance3b6f6706-4880-47a0-be14-44ab30f5b3d1, unchanged
natural-causal-handoff-seed140-20261214 / pm_main_causal_handoff_20261214.
Fresh RCON at326289 REGISTERED,recovered330/failed0/conflicted0;
security owners12recovered/failed0. See api-leg-deployment-verify.log and
api-leg-runtime-status.json. Native shutdown log confirms all dimensions saved.
Pack183index entries matched; Visuals unchanged. Source/pack tracked clean,
pack preexisting .f0v-baseline retained; governance unrelated protocol/material-flow
WIP and original untracked audit preserved. No SSH/push/reset/config change.
No task-owned client, display, capture or monitor remains.
