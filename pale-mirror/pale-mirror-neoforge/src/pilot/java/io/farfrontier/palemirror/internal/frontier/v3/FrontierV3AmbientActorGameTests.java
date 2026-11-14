package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ActorKind;

import io.farfrontier.palemirror.frontier.v3.model.FrontierV3FixtureCatalog;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.internal.world.SourceGrayboxEntityAdmission;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.kernel.TransactionRecord;
import io.farfrontier.palemirror.frontier.v3.model.AmbientActorLease;
import io.farfrontier.palemirror.frontier.v3.model.AmbientBodyConfirmed;
import io.farfrontier.palemirror.frontier.v3.process.AmbientActorProcess;
import io.farfrontier.palemirror.frontier.v3.model.AmbientLeasePrepared;
import io.farfrontier.palemirror.frontier.v3.model.AmbientLeaseRestartAbsenceObserved;
import io.farfrontier.palemirror.frontier.v3.model.AmbientLeaseStatus;
import io.farfrontier.palemirror.frontier.v3.model.AmbientLeaseTransition;
import io.farfrontier.palemirror.frontier.v3.model.AmbientGoalKind;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrapper;
import io.farfrontier.palemirror.frontier.v3.model.DiagnosticRuntimeIdentity;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.CustodyAccount;
import io.farfrontier.palemirror.frontier.v3.model.FungibleResourceLedger;
import io.farfrontier.palemirror.frontier.v3.model.ResourceCustody;
import io.farfrontier.palemirror.frontier.v3.model.ResourceLot;
import io.farfrontier.palemirror.frontier.v3.model.StrategicObjective;
import io.farfrontier.palemirror.frontier.v3.model.StrategicObjectiveKind;
import io.farfrontier.palemirror.frontier.v3.model.StrategicObjectiveStatus;
import io.farfrontier.palemirror.frontier.v3.model.StrategicPlanState;
import io.farfrontier.palemirror.frontier.v3.model.StrategicTask;
import io.farfrontier.palemirror.frontier.v3.model.StrategicTaskKind;
import io.farfrontier.palemirror.frontier.v3.model.StrategicTaskRequirement;
import io.farfrontier.palemirror.frontier.v3.model.StrategicTaskStatus;
import io.farfrontier.palemirror.frontier.v3.process.HiveGrowthProcess;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.SemanticTraversalArrival;
import io.farfrontier.palemirror.frontier.v3.model.TraversalCapability;
import io.farfrontier.palemirror.frontier.v3.persistence.AppendReceipt;
import io.farfrontier.palemirror.frontier.v3.persistence.CompactionReceipt;
import io.farfrontier.palemirror.frontier.v3.persistence.Durability;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierStore;
import io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage;
import io.farfrontier.palemirror.frontier.v3.persistence.SnapshotReceipt;
import io.farfrontier.palemirror.frontier.v3.persistence.SnapshotRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Materialized recovery evidence for the ambient before-effect actor lease boundary. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3AmbientActorGameTests {
    private FrontierV3AmbientActorGameTests() { }

    @GameTest(batch = "pm-frontier-v3-scene-body-lifetime", templateNamespace = "minecraft",
            template = "bastion/mobs/empty", timeoutTicks = 100)
    public static void commonBodyWaitsForDurableJournalWithoutBlockingItsHost(GameTestHelper helper) {
        var level = helper.getLevel(); var actor = new SubjectId("resident:1-1");
        var config = configurationAt(helper, new WorldId("frontier:async-body-journal"), 91L, actor);
        var store = new EphemeralStore(); var runtime = FrontierV3ServerRuntime.start(config, store, 10_000);
        initializeAdmission(level, config, store);
        var feet = helper.absolutePos(new BlockPos(0, 1, 0)); prepareFloor(level, feet);
        var lease = AmbientActorProcess.nextLease(state(runtime), actor, runtime.checkpointImage().orElseThrow().instant());
        FrontierV3CommandSubmission.submit(runtime, "async-body-prepare", actor.value(), new AmbientLeasePrepared(lease));
        publishProjectionBeforeManagedJoin(helper, level, runtime);
        helper.assertValueEqual(FrontierV3AmbientActorExecutor.materialize(level, runtime, state(runtime), actor, bodyAt(feet)),
                FrontierV3AmbientActorExecutor.Result.DEFERRED, "private insertion preparation yields before applying the native effect");
        helper.assertTrue(level.getEntity(FrontierV3AmbientActorExecutor.entityId(state(runtime), actor)) == null,
                "preparation retains the private insertion without creating a body");
        var ticket = FrontierV3BodyInsertionPermit.get(level, config.worldId(), actor);
        helper.assertTrue(ticket != null, "retain exact unstarted request, not an inserted body");
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(ticket.current(FrontierV3AmbientCarrierLedger.get(level, config.worldId())), "waiting for the exact unused insertion permit"))
                .thenExecute(() -> {
                    helper.assertValueEqual(FrontierV3AmbientActorExecutor.materialize(level, runtime, state(runtime), actor, bodyAt(feet)),
                            FrontierV3AmbientActorExecutor.Result.APPLIED, "current unused request inserts exactly one body");
                    var body = level.getEntity(FrontierV3AmbientActorExecutor.entityId(state(runtime), actor));
                    helper.assertTrue(body != null && FrontierV3BodyInsertionPermit.get(level, config.worldId(), actor) == null,
                            "the insertion attempt consumes its ticket");
                    helper.assertValueEqual(FrontierV3AmbientActorExecutor.materialize(level, runtime, state(runtime), actor, bodyAt(feet)),
                            FrontierV3AmbientActorExecutor.Result.CURRENT, "retry cannot duplicate an indexed body");
                    body.discard(); FrontierV3AmbientActorExecutor.forget(runtime); runtime.shutdown();
                }).thenSucceed();
    }

    @GameTest(batch = "pm-frontier-v3-scene-body-lifetime", templateNamespace = "minecraft",
            template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void unstartedJournalRequestCanReleaseColdCustodyWithoutInventingAnUnload(GameTestHelper helper) {
        var level = helper.getLevel(); var actor = new SubjectId("resident:1-1");
        var config = configurationAt(helper, new WorldId("frontier:async-body-cancel"), 91L, actor);
        var store = new EphemeralStore(); var runtime = FrontierV3ServerRuntime.start(config, store, 10_000);
        initializeAdmission(level, config, store);
        var feet = helper.absolutePos(new BlockPos(0, 1, 0)); prepareFloor(level, feet);
        var before = state(runtime);
        helper.assertValueEqual(FrontierV3AmbientActorExecutor.admissionDiagnostic(level, runtime, before, actor).status(),
                "NO_CURRENT_BODY_AUTHORITY", "loaded but undemanded actor must not erase the population's physical diagnostics");
        helper.assertValueEqual(state(runtime), before, "diagnostics cannot demand an incarnation");
        var lease = AmbientActorProcess.nextLease(state(runtime), actor, runtime.checkpointImage().orElseThrow().instant());
        FrontierV3CommandSubmission.submit(runtime, "async-cancel-prepare", actor.value(), new AmbientLeasePrepared(lease));
        publishProjectionBeforeManagedJoin(helper, level, runtime);
        helper.assertValueEqual(FrontierV3AmbientActorExecutor.materialize(level, runtime, state(runtime), actor, bodyAt(feet)),
                FrontierV3AmbientActorExecutor.Result.DEFERRED, "request is known not to have attempted insertion");
        helper.assertTrue(FrontierV3ActorBodyCustody.releaseUnstartedAbsence(level, runtime, actor),
                "positive unstarted ticket permits the ordinary canonical release");
        var ledger = FrontierV3AmbientCarrierLedger.get(level, config.worldId());
        helper.assertTrue(FrontierV3BodyInsertionPermit.get(level, config.worldId(), actor) == null
                        && level.getEntity(FrontierV3AmbientActorExecutor.entityId(state(runtime), actor)) == null,
                "a late disk completion cannot resurrect the cancelled request");
        helper.assertValueEqual(ledger.firstAdmission(actor).orElseThrow().phase(), FrontierV3ActorFirstAdmission.Phase.NEVER_CREATED,
                "cancelled before-effect request preserves unused creation permission");
        helper.assertFalse(ledger.hasBodyDeparture(actor), "no fabricated native departure receipt");
        FrontierV3AmbientActorExecutor.forget(runtime); runtime.shutdown(); helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-scene-body-lifetime", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void finalAmbientUnloadRetainsDamageAndWaitsForSavedAbsence(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SubjectId resident = new SubjectId("resident:1-1");
        BlockPos origin = helper.absolutePos(new BlockPos(0, 1, 0)); prepareFloor(level, origin);
        var config = configurationAt(helper, new WorldId("frontier:ambient-unload-game-test"), 91L, resident);
        var store = new EphemeralStore();
        var runtime = FrontierV3ServerRuntime.start(config, store, 10_000);
        initializeAdmission(level, config, store);
        var lease = AmbientActorProcess.nextLease(state(runtime), resident, runtime.checkpointImage().orElseThrow().instant());
        FrontierV3CommandSubmission.submit(runtime, "ambient-unload-prepare", resident.value(), new AmbientLeasePrepared(lease));
        publishProjectionBeforeManagedJoin(helper, level, runtime);
        helper.assertValueEqual(FrontierV3BodyAdmissionGameTestFixture.ambient(level, state(runtime), resident, bodyAt(origin)),
                FrontierV3AmbientActorExecutor.Result.APPLIED, "actual managed fixture body must enter Minecraft");
        helper.runAfterDelay(1L, () -> {
            var body = (Villager) level.getEntity(FrontierV3AmbientActorExecutor.entityId(state(runtime), resident));
            helper.assertTrue(body != null, "body must be indexed");
            FrontierV3ActorBodyController.confirmPresent(level, runtime, body);
            FrontierV3CommandSubmission.submit(runtime, "ambient-unload-hot", resident.value(),
                    new AmbientBodyConfirmed(resident, lease.revision(), AmbientBodyConfirmed.Boundary.ADMISSION, lease.handoffBody(), lease.handoffBody(),
                            io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.current(state(runtime), resident), java.util.Optional.empty()));
            body.setHealth(9.0F);
            helper.assertTrue(FrontierV3ActorBodyController.inspectCurrent(level, runtime, body),
                    "the common indexed observer must retain damage before departure");
            var ledger = FrontierV3AmbientCarrierLedger.get(level, state(runtime).bootstrap().worldId());
            helper.assertFalse(FrontierV3ActorBodyController.observeLeave(level, runtime, body),
                    "a live/tracking-end observation must not become final departure evidence");
            helper.assertFalse(FrontierV3AmbientActorExecutor.releaseUnloadedReservedColdContinuation(level, runtime,
                    state(runtime), resident, state(runtime).ambientLeases().get(resident)), "missing witness must not release a physical owner");
            body.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            helper.assertTrue(FrontierV3ActorBodyController.observeLeave(level, runtime, body),
                    "actual final removal reason and exact stamped authority must admit the observation");
            helper.assertValueEqual(ledger.bodyDeparture(resident).orElseThrow().observed().health(),
                    io.farfrontier.palemirror.frontier.v3.api.FixedScalar.whole(9L), "final damage must be retained");
            helper.assertFalse(ledger.hasCarrier(resident), "observation itself must not transfer custody");
            helper.runAfterDelay(1L, () -> {
                try {
                    helper.assertFalse(FrontierV3AmbientActorExecutor.releaseUnloadedReservedColdContinuation(level, runtime,
                            state(runtime), resident, state(runtime).ambientLeases().get(resident)),
                            "removal callback without entity write and storage sync cannot grant COLD");
                    helper.assertValueEqual(state(runtime).ambientLeases().get(resident).status(), AmbientLeaseStatus.HOT,
                            "unsaved departure must retain the unresolved scope");
                    helper.assertValueEqual(state(runtime).actorLocations().get(resident).condition().health(),
                            io.farfrontier.palemirror.frontier.v3.api.FixedScalar.whole(9L), "release must not restore old health");
                    helper.assertFalse(ledger.hasCarrier(resident), "an unsaved callback is not reconstruction permission");
                    helper.assertTrue(ledger.bodyDeparture(resident).isPresent(), "the exact departure evidence must be retained");
                    helper.assertTrue(io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.retainsPhysicalCustody(state(runtime), resident),
                            "physical ambiguity cannot permit competing COLD progress");
                    helper.succeed();
                } finally { FrontierV3AmbientActorExecutor.forget(runtime); runtime.shutdown(); }
            });
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-body-lifetime", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void reservationReleaseKeepsLoadedBodyAndObservedHealth(GameTestHelper helper) {
        verifyReservationRelease(helper, false);
    }

    @GameTest(batch = "pm-frontier-v3-scene-body-lifetime", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void interruptedScopeClosureResumesWithoutBodyTransfer(GameTestHelper helper) {
        verifyReservationRelease(helper, true);
    }

    private static void verifyReservationRelease(GameTestHelper helper, boolean interrupted) {
        verifyReservationRelease(helper, interrupted, false);
    }

    @GameTest(batch = "pm-frontier-v3-scene-body-lifetime", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void preparedScopeClosureKeepsConfirmedBody(GameTestHelper helper) {
        verifyReservationRelease(helper, false, true);
    }

    @GameTest(batch = "pm-frontier-v3-scene-body-lifetime", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void restartUnknownScopeClosesOnlyExactLoadedBody(GameTestHelper helper) {
        verifyReservationRelease(helper, false, false, true);
    }








    @GameTest(batch = "pm-frontier-v3-scene-body-lifetime", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void commonBirthAndActivityReplacementKeepOneUnmodifiedPhysicalBody(GameTestHelper helper) {
        var level = helper.getLevel();
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:single-body-lifetime"), 91L));
        var actor = state.humanPopulation().residents().keySet().stream().sorted().findFirst().orElseThrow();
        var foodLot = new SubjectId("lot:scene-birth-personal-food");
        var handLot = new SubjectId("lot:scene-birth-prepared-hand");
        var economicOwner = state.humanPopulation().residents().get(actor).settlementId();
        var pocket = new io.farfrontier.palemirror.frontier.v3.model.ActorItemSlot.Pocket(1);
        var mainHand = new io.farfrontier.palemirror.frontier.v3.model.ActorItemSlot.Hand(
                io.farfrontier.palemirror.frontier.v3.model.ActorContainerItemOrder.Hand.MAIN);
        var resources = state.inventory().fungibleResources()
                .issue(new ResourceLot(foodLot, economicOwner, "minecraft:bread", 1, "scene birth regression", List.of()),
                        new CustodyAccount(new SubjectId("custody:scene-birth-personal-food"), new ResourceCustody.Actor(actor),
                                java.util.Map.of(foodLot, 1), java.util.Map.of(), Optional.of(pocket)))
                .issue(new ResourceLot(handLot, economicOwner, "minecraft:wheat", 7, "scene birth regression", List.of()),
                        new CustodyAccount(new SubjectId("custody:scene-birth-prepared-hand"), new ResourceCustody.Actor(actor),
                                java.util.Map.of(handLot, 7), java.util.Map.of(), Optional.of(mainHand)));
        state = state.withInventory(state.inventory().withFungibleResources(resources));
        var presence = state.actorExecutions().next(actor,
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.PRESENCE, actor);
        state = io.farfrontier.palemirror.frontier.v3.model.ActorExecutionComposition.LIFECYCLE
                .prepareVacant(state, presence).commit(state, io.farfrontier.palemirror.frontier.v3.model.FrontierWorldStateUpdate.begin());
        state = io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.demand(state, actor);
        var bodyId = io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.current(state, actor);
        var declaration = FrontierV3AmbientActorExecutor.carrierDeclaration(state, actor,
                FrontierV3AmbientActorExecutor.entityId(state, actor),
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, bodyId.physicalEpoch());
        var binding = FrontierV3ActorOwnerBinding.body(declaration);
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        helper.assertTrue(ledger.registerFirstAdmission(FrontierV3ActorFirstAdmission.neverCreated(
                new FrontierV3ActorFirstAdmission.Identity(actor, declaration.kind(), declaration.entityId()))),
                "fixture must explicitly issue first-admission permission");
        var feet = helper.absolutePos(new BlockPos(0, 1, 0)); prepareFloor(level, feet);
        var support = bodyAt(feet).supportingSurface();
        var request = new FrontierV3ActorBodyController.BirthRequest(
                FrontierV3ActorCarrierComposition.InventoryEntry.SCENE_BODY, binding, List.of(support),
                new FrontierV3NavigationScope.Restricted(io.farfrontier.palemirror.frontier.v3.model.LocalNavigationEnvelope.around(
                        support.standingBody(), support.standingBody())),
                FrontierV3StandingPosition::aboveExactFloor, surface -> FrontierV3BodyPlacement.Permission.exact(surface.equals(support)), body -> {
                    body.setHealth(7.0F);
                    body.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHEAT, 7));
                    return true; // Scene callback intentionally does not prepare personal pockets.
                });
        var rejectedRequest = new FrontierV3ActorBodyController.BirthRequest(request.requester(), binding,
                request.surfaces(), request.scope(), request.standing(), request.placementPermission(), body -> {
                    body.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHEAT, 6));
                    return true;
                });
        helper.assertValueEqual(FrontierV3BodyAdmissionGameTestFixture.body(level, state, rejectedRequest),
                FrontierV3ActorBodyController.Result.CONFLICT, "wrong preprojected hand cannot be silently overwritten");
        helper.assertTrue(level.getEntity(declaration.entityId()) == null, "bad inventory cannot enter the native index");
        helper.assertValueEqual(FrontierV3BodyAdmissionGameTestFixture.body(level, state, request),
                FrontierV3ActorBodyController.Result.APPLIED, "only the common boundary creates the body");
        var body = (net.minecraft.world.entity.Mob) level.getEntity(declaration.entityId());
        helper.assertTrue(body != null, "the common body is indexed");
        helper.assertTrue(FrontierV3ActorResourceSlots.get(body, pocket).is(net.minecraft.world.item.Items.BREAD)
                        && FrontierV3ActorResourceSlots.get(body, pocket).getCount() == 1,
                "scene-created body must already carry its exact sparse personal food account");
        helper.assertValueEqual(body.getMainHandItem().getCount(), 7, "correct family-prepared hand is preserved");
        FrontierV3ActorResourceSlots.set(body, pocket, net.minecraft.world.item.ItemStack.EMPTY);
        boolean rejectedRelease = false;
        try { FrontierV3ActorCarryProjection.requireMatches(state, actor, body); }
        catch (IllegalArgumentException mismatch) {
            rejectedRelease = mismatch.getMessage().contains("custody:scene-birth-personal-food")
                    && mismatch.getMessage().contains("Pocket[index=1]");
        }
        helper.assertTrue(rejectedRelease, "release precondition diagnoses the exact missing personal slot");
        helper.assertTrue(FrontierV3ActorResourceSlots.get(body, pocket).isEmpty(), "validation cannot mint missing stock");
        FrontierV3ActorResourceSlots.set(body, pocket, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD, 1));
        state = io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.running(state, bodyId);
        var successor = state.actorExecutions().next(actor,
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.PRESENCE, actor);
        final var next = io.farfrontier.palemirror.frontier.v3.model.ActorExecutionComposition.LIFECYCLE
                .prepareBegin(state, successor, presence.generation())
                .commit(state, io.farfrontier.palemirror.frontier.v3.model.FrontierWorldStateUpdate.begin());
        final var baseline = state;
        var pose = body.position(); var metadata = body.getPersistentData().copy();
        helper.assertValueEqual(FrontierV3AmbientActorExecutor.materialize(level, next, actor,
                        next.actorLocations().get(actor).body()), FrontierV3AmbientActorExecutor.Result.CURRENT,
                "a changed activity adopts no new physical incarnation");
        helper.assertTrue(level.getEntity(declaration.entityId()) == body, "same Java object and UUID");
        helper.assertValueEqual(body.position(), pose, "activity replacement cannot teleport");
        helper.assertValueEqual(body.getHealth(), 7.0F, "activity replacement cannot heal");
        helper.assertValueEqual(body.getPersistentData(), metadata, "activity replacement cannot restamp body metadata");
        helper.assertFalse(metadata.contains(FrontierV3SceneExecutor.LEASE_KEY)
                || metadata.contains(FrontierV3SceneExecutor.REVISION_KEY), "birth has no scene ownership metadata");
        var duplicate = net.minecraft.world.entity.EntityType.VILLAGER.create(level);
        if (duplicate == null) throw new IllegalStateException("missing duplicate fixture body");
        duplicate.setUUID(declaration.entityId()); binding.stamp(duplicate);
        helper.assertFalse(FrontierV3ActorBodyController.retainsRecordedBody(level, next, duplicate),
                "pending admission cannot retain another Java object at the indexed UUID");
        helper.assertFalse(FrontierV3ActorBodyController.recognizesRecordedBody(level, next, duplicate),
                "common lifetime recognition cannot confirm another object at the same UUID");
        helper.assertTrue(FrontierV3ActorBodyController.recognizesRecordedBody(level, next, body),
                "the exact body remains recognized without an ambient or scene scope");
        body.getPersistentData().putLong(FrontierV3ActorCarrierComposition.EPOCH_KEY, declaration.epoch() + 1L);
        helper.assertValueEqual(FrontierV3AmbientActorExecutor.materialize(level, baseline, actor,
                        baseline.actorLocations().get(actor).body()), FrontierV3AmbientActorExecutor.Result.CONFLICT,
                "a similar physical tuple cannot acquire the canonical incarnation");
        helper.assertTrue(level.getEntity(declaration.entityId()) == body, "rejection cannot remove or replace the body");
        binding.stamp(body); body.discard(); helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-scene-body-lifetime", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void directPreparedCancellationCannotBypassMissingHistory(GameTestHelper helper) {
        var runtime = FrontierV3ServerRuntime.start(FrontierWorldRuntimeDefinition.configuration(
                new WorldId("frontier:prepared-cancel-missing-history"), 91L), new EphemeralStore(), 10_000);
        SubjectId actor = new SubjectId("resident:1-1");
        var first = AmbientActorProcess.nextLease(state(runtime), actor, runtime.checkpointImage().orElseThrow().instant());
        FrontierV3CommandSubmission.submit(runtime, "missing-history-first", actor.value(), new AmbientLeasePrepared(first));
        FrontierV3CommandSubmission.submit(runtime, "missing-history-drain", actor.value(), new AmbientLeaseTransition(actor, AmbientLeaseStatus.DRAINING));
        FrontierV3CommandSubmission.submit(runtime, "missing-history-close", actor.value(),
                new io.farfrontier.palemirror.frontier.v3.model.AmbientLeaseReleased(actor, first.handoffBody(), state(runtime).actorLocations().get(actor).condition().health()));
        var next = AmbientActorProcess.nextLease(state(runtime), actor, runtime.checkpointImage().orElseThrow().instant());
        FrontierV3CommandSubmission.submit(runtime, "missing-history-next", actor.value(), new AmbientLeasePrepared(next));
        var before = runtime.checkpointImage().orElseThrow();
        helper.assertTrue(next.revision() > 1L, "fixture must be a historical generation");
        helper.assertTrue(FrontierV3AmbientActorExecutor.abandonPreparedForReservation(helper.getLevel(), runtime,
                state(runtime), actor, next).isEmpty(), "direct reserved caller must not bypass custody evidence");
        helper.assertValueEqual(runtime.checkpointImage().orElseThrow(), before, "rejection must leave canonical head unchanged");
        FrontierV3AmbientActorExecutor.forget(runtime);
        helper.succeed();
    }

    private static void verifyReservationRelease(GameTestHelper helper, boolean interrupted, boolean prepared) {
        verifyReservationRelease(helper, interrupted, prepared, false);
    }
    private static void verifyReservationRelease(GameTestHelper helper, boolean interrupted, boolean prepared, boolean restart) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(0, 1, 0)); prepareFloor(level, origin);
        SubjectId resident = new SubjectId("resident:1-1");
        var config = configurationAt(helper,
                new WorldId(restart ? "frontier:restart-scope-game-test" : prepared ? "frontier:prepared-scope-game-test"
                        : interrupted ? "frontier:interrupted-scope-game-test" : "frontier:reservation-scope-game-test"),
                91L, resident);
        var store = new EphemeralStore();
        var runtime = FrontierV3ServerRuntime.start(config, store, 10_000);
        initializeAdmission(level, config, store);
        var lease = AmbientActorProcess.nextLease(state(runtime), resident, runtime.checkpointImage().orElseThrow().instant());
        FrontierV3CommandSubmission.submit(runtime, "reservation-carrier-prepare", resident.value(), new AmbientLeasePrepared(lease));
        publishProjectionBeforeManagedJoin(helper, level, runtime);
        helper.assertValueEqual(FrontierV3BodyAdmissionGameTestFixture.ambient(level, state(runtime), resident, bodyAt(origin)),
                FrontierV3AmbientActorExecutor.Result.APPLIED, "the test must create its actual managed body");
        helper.runAfterDelay(1L, () -> {
            var body = (Villager) level.getEntity(FrontierV3AmbientActorExecutor.entityId(state(runtime), resident));
            helper.assertTrue(body != null, "the body must be indexed before release");
            FrontierV3ActorBodyController.confirmPresent(level, runtime, body);
            if (!prepared) FrontierV3CommandSubmission.submit(runtime, "reservation-carrier-hot", resident.value(),
                    new AmbientBodyConfirmed(resident, lease.revision(), AmbientBodyConfirmed.Boundary.ADMISSION, lease.handoffBody(), lease.handoffBody(),
                            io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.current(state(runtime), resident), java.util.Optional.empty()));
            body.setHealth(7.0F);
            var pose = body.position();
            var metadata = body.getPersistentData().copy();
            var physical = io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.current(state(runtime), resident);
            if (restart) {
                FrontierV3CommandSubmission.submit(runtime, "restart-unknown", resident.value(),
                        new AmbientLeaseTransition(resident, AmbientLeaseStatus.UNKNOWN_AFTER_RESTART));
                long epoch = physical.physicalEpoch();
                body.getPersistentData().putLong(FrontierV3ActorCarrierComposition.EPOCH_KEY, epoch + 1L);
                var before = runtime.checkpointImage().orElseThrow();
                helper.assertTrue(FrontierV3AmbientActorExecutor.drainForAdmission(runtime, body).isEmpty(),
                        "a different physical generation cannot close the unknown scope");
                helper.assertValueEqual(runtime.checkpointImage().orElseThrow(), before, "wrong generation must not mutate canonical state");
                body.getPersistentData().putLong(FrontierV3ActorCarrierComposition.EPOCH_KEY, epoch);
            }
            if (interrupted) FrontierV3CommandSubmission.submit(runtime, "interrupted-draining", resident.value(),
                    new AmbientLeaseTransition(resident, AmbientLeaseStatus.DRAINING));
            if (prepared) {
                helper.assertValueEqual(state(runtime).ambientLeases().get(resident).status(), AmbientLeaseStatus.PREPARED,
                        "physical presence confirmation is independent of ambient HOT confirmation");
            }
            helper.assertTrue(FrontierV3AmbientActorExecutor.drainForAdmission(runtime, body).isPresent(),
                    "scope closure must use the common indexed observation");
            helper.assertValueEqual(state(runtime).ambientLeases().get(resident).status(), AmbientLeaseStatus.CLOSED,
                    "only the activity projection closes");
            helper.assertValueEqual(state(runtime).actorLocations().get(resident).condition().health(),
                    io.farfrontier.palemirror.frontier.v3.api.FixedScalar.whole(7L), "release must retain observed damage");
            var ledger = FrontierV3AmbientCarrierLedger.get(level, state(runtime).bootstrap().worldId());
            helper.assertFalse(ledger.hasCarrier(resident), "a loaded body cannot be replaced by an inactive carrier");
            try {
                helper.assertTrue(FrontierV3AmbientCarrierLedger.load(ledger.save(new net.minecraft.nbt.CompoundTag(), level.registryAccess()), level.registryAccess())
                        .firstAdmission(resident).isPresent(), "the common body history must remain durable");
            } catch (java.io.UncheckedIOException failure) { throw failure; }
            helper.assertTrue(level.getEntity(body.getUUID()) == body && !body.isRemoved(), "scope closure retains the exact loaded object");
            helper.assertValueEqual(body.position(), pose, "scope closure cannot teleport");
            helper.assertValueEqual(body.getPersistentData(), metadata, "scope closure cannot retag the body");
            helper.assertValueEqual(io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.current(state(runtime), resident),
                    physical, "scope closure cannot allocate another body epoch");
            helper.assertTrue(io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.retainsPhysicalCustody(state(runtime), resident),
                    "closing the scope does not grant COLD while the body remains loaded");
            var next = AmbientActorProcess.nextLease(state(runtime), resident, runtime.checkpointImage().orElseThrow().instant());
            FrontierV3CommandSubmission.submit(runtime, "reservation-carrier-next", resident.value(), new AmbientLeasePrepared(next));
            helper.runAfterDelay(1L, () -> {
                try {
                    helper.assertFalse(FrontierV3AmbientActorExecutor.abandonUndemandedPrepared(level, runtime, state(runtime), resident, next),
                            "a loaded body cannot be cancelled as never inserted");
                    helper.assertValueEqual(FrontierV3AmbientActorExecutor.materialize(level, runtime, state(runtime), resident, bodyAt(origin)),
                            FrontierV3AmbientActorExecutor.Result.CURRENT, "the next scope must reuse the exact same body");
                    helper.assertTrue(FrontierV3AmbientActorExecutor.drainForAdmission(runtime, body).isPresent(),
                            "the next loaded scope can close without body transfer");
                    helper.assertValueEqual(state(runtime).ambientLeases().get(resident).status(), AmbientLeaseStatus.CLOSED,
                            "the next canonical owner must be able to acquire the worker");
                    helper.assertTrue(level.getEntity(body.getUUID()) == body && !body.isRemoved(), "successive scopes cannot remove the body");
                    body.discard();
                    helper.succeed();
                } finally { FrontierV3AmbientActorExecutor.forget(runtime); runtime.shutdown(); }
            });
        });
    }

    static io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration<FrontierWorldState,
            io.farfrontier.palemirror.frontier.v3.model.FrontierWorldProjection> configurationAt(
            GameTestHelper helper, WorldId world, long seed, SubjectId actor) {
        var original = FrontierWorldRuntimeDefinition.configuration(world, seed);
        var canonical = original.initialState().actorLocations().get(actor).body();
        var feet = helper.absolutePos(new BlockPos(0, 1, 0));
        // Translate immutable initial geometry into the randomly positioned GameTest
        // cell. Do not relocate a runtime actor or loosen production bounds.
        return FrontierWorldRuntimeDefinition.configuration(FrontierV3BootstrapGameTestFixtures.translatedBootstrap(
                original.initialState().bootstrap(), feet.getX() - canonical.x(), feet.getY() - canonical.y(), feet.getZ() - canonical.z()));
    }

    static void initializeAdmission(ServerLevel level,
            io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration<FrontierWorldState,
                    io.farfrontier.palemirror.frontier.v3.model.FrontierWorldProjection> config, FrontierStore store) {
        var ledger = FrontierV3AmbientCarrierLedger.get(level, config.worldId());
        FrontierV3ActorFirstAdmissionBootstrap.initialize(ledger, config.initialState(), store.recover(config.worldId()),
                () -> ledger.setDirty());
    }

    static void prepareFloor(ServerLevel level, BlockPos position) {
        level.setBlock(position.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(position, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(position.above(), Blocks.AIR.defaultBlockState(), 3);
    }
    /** Mirrors the registered production order: projection publishes before ambient Entity admission. */
    static void publishProjectionBeforeManagedJoin(GameTestHelper helper, ServerLevel level,
                                                           FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        FrontierV3AftermathOwnerComposition.projection(level, runtime);
        helper.assertTrue(FrontierV3GrayboxExecutor.admissionProvider(runtime, runtime.decodedState().orElseThrow()).isPresent(),
                "the projection owner must publish provider truth before a restored ambient Entity joins");
    }
    static BodyPosition bodyAt(BlockPos feet) { return new BodyPosition(feet.getX(), feet.getY(), feet.getZ()); }
    static FrontierWorldState state(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        return runtime.decodedState().orElseThrow();
    }
    static final class EphemeralStore implements FrontierStore {
        @Override public RecoveryImage recover(WorldId worldId) { return new RecoveryImage(worldId, Optional.empty(), List.of()); }
        @Override public AppendReceipt append(TransactionRecord transaction, Durability durability) {
            return new AppendReceipt(transaction.id(), transaction.revision(), durability, transaction.revision().value());
        }
        @Override public SnapshotReceipt installSnapshot(SnapshotRecord snapshot) { throw new UnsupportedOperationException("GameTest does not checkpoint"); }
        @Override public CompactionReceipt compact(WorldId worldId, io.farfrontier.palemirror.frontier.v3.api.Revision coveredRevision) {
            throw new UnsupportedOperationException("GameTest does not compact");
        }
    }
    @GameTest(batch = "pm-frontier-v3-scene-body-lifetime", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void cancelledNeverCreatedLeaseStillAdmitsOneBodyOnNextRevision(GameTestHelper helper) {
        var config = configurationAt(helper, new WorldId("frontier:first-cancel-retry"), 91L, new SubjectId("resident:1-1"));
        var runtime = FrontierV3ServerRuntime.start(config, new EphemeralStore(), 10_000);
        var level = helper.getLevel(); var actor = new SubjectId("resident:1-1");
        var ledger = FrontierV3AmbientCarrierLedger.get(level, config.worldId());
        FrontierV3ActorFirstAdmissionBootstrap.initialize(ledger, config.initialState(),
                new io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage(config.worldId(), java.util.Optional.empty(), List.of()),
                () -> ledger.setDirty());
        var first = AmbientActorProcess.nextLease(state(runtime), actor, runtime.checkpointImage().orElseThrow().instant());
        FrontierV3CommandSubmission.submit(runtime, "first-cancel-prepare", actor.value(), new AmbientLeasePrepared(first));
        helper.assertTrue(FrontierV3AmbientActorExecutor.abandonPreparedForReservation(level, runtime, state(runtime), actor, first).isPresent(),
                "unconsumed initial permit permits ordinary preparation cancellation");
        helper.assertValueEqual(ledger.firstAdmission(actor).orElseThrow().phase(), FrontierV3ActorFirstAdmission.Phase.NEVER_CREATED,
                "cancellation must retain unused permission instead of inventing an inactive body");
        var next = AmbientActorProcess.nextLease(state(runtime), actor, runtime.checkpointImage().orElseThrow().instant());
        helper.assertValueEqual(next.revision(), 2L, "fixture must exercise the formerly stranded second lease");
        FrontierV3CommandSubmission.submit(runtime, "first-cancel-retry", actor.value(), new AmbientLeasePrepared(next));
        helper.assertFalse(FrontierV3AmbientActorExecutor.admissionDiagnostic(level, runtime, state(runtime), actor)
                .status().equals("CARRIER_MISSING"), "unused permit must not be diagnosed as missing solely from revision2");
        var feet = helper.absolutePos(new BlockPos(0, 1, 0)); prepareFloor(level, feet);
        publishProjectionBeforeManagedJoin(helper, level, runtime);
        helper.assertValueEqual(FrontierV3BodyAdmissionGameTestFixture.ambient(level, runtime, state(runtime), actor, bodyAt(feet)),
                FrontierV3AmbientActorExecutor.Result.APPLIED, "second lease must create the first body through the runtime-aware boundary");
        helper.assertValueEqual(ledger.firstAdmission(actor).orElseThrow().phase(), FrontierV3ActorFirstAdmission.Phase.PENDING,
                "insertion is not an entity-save acknowledgement");
        helper.assertFalse(FrontierV3AmbientActorExecutor.abandonPreparedForReservation(level, runtime, state(runtime), actor, next).isPresent(),
                "in-flight body cannot be cancelled as never created");
        helper.runAfterDelay(1L, () -> {
            var body = level.getEntity(FrontierV3AmbientActorExecutor.entityId(state(runtime), actor));
            helper.assertTrue(body instanceof Villager, "exact first body must become indexed");
            helper.assertValueEqual(FrontierV3AmbientActorExecutor.materialize(level, runtime, state(runtime), actor, bodyAt(feet)),
                    FrontierV3AmbientActorExecutor.Result.CURRENT, "ordinary retry must reuse the existing body");
            helper.assertTrue(level.getEntity(body.getUUID()) == body, "no replacement body on retry");
            body.discard(); FrontierV3AmbientActorExecutor.forget(runtime); helper.succeed();
        });
    }
    @GameTest(batch = "pm-frontier-v3-scene-body-lifetime", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void proofBackedFirstResidentAdmissionCreatesOnlyItsOriginalUuid(GameTestHelper helper) {
        var world = new WorldId("frontier:proof-backed-first-resident-native");
        var config = configurationAt(helper, world, 91L, new SubjectId("resident:1-1"));
        var store = new EphemeralStore();
        var runtime = FrontierV3ServerRuntime.start(config, store, 10_000);
        var level = helper.getLevel();
        var ledger = FrontierV3AmbientCarrierLedger.get(level, world);
        FrontierV3ActorFirstAdmissionBootstrap.initialize(ledger, config.initialState(), store.recover(world),
                () -> ledger.setDirty());
        var actor = new SubjectId("resident:1-1");
        var lease = AmbientActorProcess.nextLease(state(runtime), actor, runtime.checkpointImage().orElseThrow().instant());
        FrontierV3CommandSubmission.submit(runtime, "proof-backed-prepare", actor.value(), new AmbientLeasePrepared(lease));
        var declaration = FrontierV3AmbientActorExecutor.carrierDeclaration(state(runtime), actor, FrontierV3AmbientActorExecutor.entityId(state(runtime), actor), FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 1L);
        var binding = FrontierV3ActorOwnerBinding.body(declaration);
        helper.assertTrue(ledger.beginFirstAdmission(binding), "fixture must durably retain its original first attempt");
        ledger.setDirty();
        helper.assertTrue(ledger.rearmFirstAdmissionAfterAbsence(ledger.firstAdmission(actor).orElseThrow(), "a".repeat(64)),
                "fixture must retain the typed proof-backed permission");
        ledger.setDirty();
        var feet = helper.absolutePos(new BlockPos(0, 1, 0)); prepareFloor(level, feet);
        publishProjectionBeforeManagedJoin(helper, level, runtime);
        helper.startSequence().thenWaitUntil(()->helper.assertValueEqual(
                FrontierV3AmbientActorExecutor.materialize(level,runtime,state(runtime),actor,bodyAt(feet)),
                FrontierV3AmbientActorExecutor.Result.APPLIED,"ordinary ambient owner must consume the proof-backed permission"))
                .thenExecute(()->{
        var pending = ledger.firstAdmission(actor).orElseThrow();
        helper.assertValueEqual(pending.phase(), FrontierV3ActorFirstAdmission.Phase.PENDING,
                "real entity insertion does not acknowledge an unsaved body");
        helper.assertValueEqual(pending.absenceReceipt().orElseThrow(), "a".repeat(64),
                "the exact offline proof reference survives admission");
                }).thenExecute(()->{
        helper.runAfterDelay(1L, () -> {
            try {
                var body = level.getEntity(declaration.entityId());
                helper.assertTrue(body instanceof Villager && body.isAlive(), "original resident UUID must be indexed once");
                helper.assertValueEqual(FrontierV3AmbientActorExecutor.materialize(level, runtime, state(runtime), actor, bodyAt(feet)),
                        FrontierV3AmbientActorExecutor.Result.CURRENT, "repeat must reuse the same body");
                helper.assertTrue(level.getEntity(declaration.entityId()) == body, "proof-backed retry cannot duplicate the actor");
                body.discard(); helper.succeed();
            } finally { FrontierV3AmbientActorExecutor.forget(runtime); runtime.shutdown(); }
        });
                });
    }
}
