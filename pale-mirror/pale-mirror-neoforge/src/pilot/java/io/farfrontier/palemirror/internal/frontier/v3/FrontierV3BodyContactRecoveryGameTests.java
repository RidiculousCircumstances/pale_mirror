package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Native placement of an explicitly retained unsupported pose; not a live-world incident replay. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3BodyContactRecoveryGameTests {
    private FrontierV3BodyContactRecoveryGameTests() { }

    @GameTest(batch = "pm-frontier-v3-scene-body-lifetime", templateNamespace = "minecraft",
            template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void fencedReconstructionSettlesOneKnownStepWithoutGrantingBirthFromAbsence(GameTestHelper helper) {
        reconstruct(helper, false);
    }

    @GameTest(batch = "pm-frontier-v3-scene-body-lifetime", templateNamespace = "minecraft",
            template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void fencedReconstructionRefinesPartialContactWithinSavedCellWithoutClimbingANewBlock(GameTestHelper helper) {
        reconstruct(helper, true);
    }

    private static void reconstruct(GameTestHelper helper, boolean partial) {
        var level = helper.getLevel(); var actor = new SubjectId("resident:1-1");
        var state = FrontierV3AmbientActorGameTests.configurationAt(helper,
                new WorldId(partial ? "frontier:partial-contact-reconstruction" : "frontier:known-contact-reconstruction"), 91L, actor).initialState();
        var standing = state.actorLocations().get(actor).body();
        var pose = new BodyPosition(standing.x(), standing.y() + (partial ? 0 : 1), standing.z());
        if (partial) state = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryObserved(
                state.navigationGeometry().revision(), Map.of(new BlockPosition(pose.x(), pose.y(), pose.z()),
                    io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation.known(
                        new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell(
                            new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape(List.of(
                                new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape.Box(0,0,0,1,.5,1))), true))))
                .apply(state, io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryObserved.OWNER);
        state = state.withActorBody(actor, pose);
        var presence = state.actorExecutions().next(actor, ActorActivityKind.PRESENCE, actor);
        state = ActorExecutionComposition.LIFECYCLE.prepareVacant(state, presence).commit(state, FrontierWorldStateUpdate.begin());
        state = ActorBodyAuthority.demand(state, actor);
        var first = ActorBodyAuthority.current(state, actor);
        var declaration = FrontierV3AmbientActorExecutor.carrierDeclaration(state, actor,
                FrontierV3AmbientActorExecutor.entityId(state, actor), FrontierV3ActorCarrierComposition.Representation.LIVE_BODY,
                first.physicalEpoch());
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        helper.assertTrue(ledger.registerFirstAdmission(FrontierV3ActorFirstAdmission.neverCreated(
                new FrontierV3ActorFirstAdmission.Identity(actor, ActorKind.RESIDENT, declaration.entityId()))), "declare fixture history");
        helper.assertTrue(ledger.beginFirstAdmission(FrontierV3ActorOwnerBinding.body(declaration))
                && ledger.fence(declaration.inactiveCarrier(), 1, 1), "fixture retains typed absence of the earlier incarnation");
        state = ActorBodyAuthority.demand(ActorBodyAuthority.released(state, first), actor);
        var next = ActorBodyAuthority.current(state, actor);
        var binding = FrontierV3ActorOwnerBinding.body(declaration.liveBody(declaration.owner(), 0, next.physicalEpoch()));
        var ground = partial ? SurfaceAnchor.at(pose.x(), pose.y(), pose.z()) : standing.supportingSurface();
        FrontierV3AmbientActorGameTests.prepareFloor(level, new BlockPos(standing.x(), standing.y(), standing.z()));
        var scope = new FrontierV3NavigationScope.Restricted(LocalNavigationEnvelope.around(standing, pose));
        var request = new FrontierV3ActorBodyController.BirthRequest(FrontierV3ActorCarrierComposition.InventoryEntry.SCENE_BODY,
                binding, List.of(pose.supportingSurface()), scope, FrontierV3StandingPosition::aboveExactFloor,
                surface -> FrontierV3BodyPlacement.Permission.exact(surface.equals(pose.supportingSurface())), body -> true, Optional.of(pose));
        helper.assertValueEqual(FrontierV3ActorBodyController.admission(state, binding, ledger, false),
                FrontierV3ActorBodyController.Admission.RECONSTRUCTION, "exact history is reconstruction, never first birth");
        helper.assertTrue(FrontierV3ActorBodyController.resumableAdmission(level, state, binding), "whole-set scene recovery can resume it");
        var raised = new BlockPos(pose.x(), pose.y() - (partial ? 0 : 1), pose.z());
        level.setBlock(raised, net.minecraft.world.level.block.Blocks.BLUE_CONCRETE.defaultBlockState(), 3);
        helper.assertTrue(FrontierV3ActorBodyController.reconstructionContact(state, pose,
                io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER,
                surface -> FrontierV3StandingPosition.hasExactStandingColumn(level, surface.support())
                        && (surface.y() != pose.y() || FrontierV3SemanticMovement.point(level, surface).y < pose.y() + 1.0D)).isEmpty(),
                "a native supported pose must not settle into the solid block above an older surveyed floor");
        level.setBlock(raised, (partial ? net.minecraft.world.level.block.Blocks.OAK_SLAB
                : net.minecraft.world.level.block.Blocks.AIR).defaultBlockState(), 3);
        helper.assertTrue(FrontierV3ActorBodyController.reconstructionContact(state, pose,
                io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER,
                surface -> FrontierV3StandingPosition.hasExactStandingColumn(level, surface.support())
                        && (surface.y() != pose.y() || FrontierV3SemanticMovement.point(level, surface).y < pose.y() + 1.0D)).filter(ground::equals).isPresent(),
                "known contact differs from the retained airborne pose");
        helper.assertValueEqual(FrontierV3BodyAdmissionGameTestFixture.body(level, state, request),
                FrontierV3ActorBodyController.Result.APPLIED, "durable common admission uses the real supported column");
        var body = level.getEntity(declaration.entityId());
        helper.assertTrue(body != null && body.blockPosition().equals(new BlockPos(standing.x(), standing.y(), standing.z()))
                && Math.abs(body.getY() - (standing.y() + (partial ? .5 : 0))) < 1e-6,
                "same UUID is physically supported without horizontal relocation");
        helper.assertValueEqual(state.actorLocations().get(actor).body(), pose, "placement cannot invent canonical goal arrival");
        helper.assertValueEqual(FrontierV3ActorBodyController.materialize(level, state, request),
                FrontierV3ActorBodyController.Result.CONFLICT, "indexed presence forbids another reconstruction");
        body.discard(); helper.succeed();
    }
}
