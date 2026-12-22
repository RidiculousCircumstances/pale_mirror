package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryObserved;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3RouteNavigationTest {
    @Test void localRefusalMayRequestDetailButCannotReclassifyTrafficOrHardFailures() {
        for (var reason : FrontierV3GoalNavigation.BlockReason.values()) {
            var result = new FrontierV3MinecraftGoalNavigation.Result(
                    FrontierV3MinecraftGoalNavigation.Status.BLOCKED, "observed-local-refusal", Optional.of(reason));
            assertEquals(reason == FrontierV3GoalNavigation.BlockReason.PATH_UNAVAILABLE
                            || reason == FrontierV3GoalNavigation.BlockReason.PATH_STALLED,
                    FrontierV3RouteNavigation.refineLocalRefusal(result),
                    "only incomplete local walking detail can ask the retained owner graph: " + reason);
        }
        var verified = new FrontierV3MinecraftGoalNavigation.Result(
                FrontierV3MinecraftGoalNavigation.Status.BLOCKED, "bounded-native-approach",
                Optional.of(FrontierV3GoalNavigation.BlockReason.PATH_UNAVAILABLE), Optional.empty(),
                List.of(SurfaceAnchor.at(3606,67,2394), SurfaceAnchor.at(3614,71,2398)));
        assertFalse(FrontierV3RouteNavigation.refineLocalRefusal(verified),
                "a verified continuation must reach the existing consumer before refusal refinement can discard it");
        assertFalse(FrontierV3RouteNavigation.refineLocalRefusal(new FrontierV3MinecraftGoalNavigation.Result(
                FrontierV3MinecraftGoalNavigation.Status.IN_PROGRESS, "native-path-active")),
                "ordinary travel cannot launch competing route work");
        assertFalse(FrontierV3RouteNavigation.refineLocalRefusal(new FrontierV3MinecraftGoalNavigation.Result(
                FrontierV3MinecraftGoalNavigation.Status.AMBIGUOUS, "stale-provider-authority")),
                "a retired body cannot acquire route work");
    }
    @Test void unchangedSemanticGoalRetainsItsAcceptedRouteWhenAdvisoryCacheDisappears() {
        var start=SurfaceAnchor.at(0,63,0);var target=SurfaceAnchor.at(60,63,0);
        var scope=new FrontierV3NavigationScope.ObservedWorld(new WorldBounds(-128,-128,256,256));
        var retained=new FrontierV3GoalNavigation.Goal(List.of(target),TraversalCapability.PEDESTRIAN,scope,Optional.empty(),
                List.of(start,start.offset(12,0,0),target));
        var refreshed=new FrontierV3GoalNavigation.Goal(List.of(target),TraversalCapability.PEDESTRIAN,scope,Optional.empty(),List.of());
        assertSame(retained,FrontierV3RouteNavigation.continuedGoal(refreshed,retained));
        var changed=new FrontierV3GoalNavigation.Goal(List.of(target.offset(0,0,1)),TraversalCapability.PEDESTRIAN,scope,Optional.empty(),List.of());
        assertSame(changed,FrontierV3RouteNavigation.continuedGoal(changed,retained));
        var restricted=new FrontierV3GoalNavigation.Goal(List.of(target),TraversalCapability.PEDESTRIAN,
                new FrontierV3NavigationScope.Restricted(LocalNavigationEnvelope.along(List.of(start,target),List.of(target))),Optional.empty(),List.of());
        assertSame(restricted,FrontierV3RouteNavigation.continuedGoal(restricted,retained),"hard scope changes cannot reuse old permission");
    }
    @Test void pickupPrefixSurvivesHandoffOnlyAtItsOwnOriginAndWithCurrentAccess() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("test:courier-prefix"), 41L));
        var knowledge = KnownPedestrianRouteKnowledge.forFrontier(state);
        var start = SurfaceAnchor.at(0, 63, 0);
        var contact = start.offset(12, 0, 0);
        var cells = List.of(start, start.offset(1, 0, 0), start.offset(2, 0, 0));
        var actor = state.bootstrap().settlements().getFirst().residents().getFirst().id();
        var job = new SubjectId("work:courier-prefix");
        var execution = new ActorExecutionId(actor, ActorActivityKind.COURIER, job, 1);
        var profile = io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER;
        var prepared = new FrontierV3PreparedDeparture(execution, profile, contact,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof.from(cells));
        var order = new MovementOrder(job, actor, 4, 2, List.of(contact), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        assertTrue(prepared.matches(execution, profile, order));
        assertEquals(cells, prepared.validated(knowledge, start).orElseThrow());
        assertFalse(order.arrivedAt(cells.getLast()));
        assertFalse(prepared.matches(new ActorExecutionId(actor, ActorActivityKind.COURIER, job, 2), profile, order));
        assertTrue(prepared.validated(knowledge.withTaskExclusions(java.util.Set.of(cells.get(1))), start).isEmpty());
        assertTrue(prepared.validated(knowledge, cells.get(1)).isEmpty());
    }
    @Test void boundedPrefixKeepsTheDistantSemanticGoal() {
        var start = SurfaceAnchor.at(288, 63, 10);
        var target = SurfaceAnchor.at(450, 63, 10);
        var goal = new FrontierV3GoalNavigation.Goal(List.of(target), TraversalCapability.PEDESTRIAN,
                new FrontierV3NavigationScope.ObservedWorld(new WorldBounds(-512,-512,1024,1024)), Optional.empty(), List.of());
        var prefix = java.util.stream.IntStream.rangeClosed(0,24).mapToObj(i->start.offset(i,0,0)).toList();
        var leg = FrontierV3RouteNavigation.leg(goal, prefix, 0);
        assertEquals(goal,leg.goal());
        assertEquals(List.of(start.offset(12,0,0),start.offset(8,0,0),start.offset(4,0,0)),leg.stations());
        var last = FrontierV3RouteNavigation.leg(goal,prefix,20);
        assertEquals(List.of(prefix.getLast()),last.stations());
        assertTrue(FrontierV3RouteNavigation.afterTransitHandoff(last,prefix.getLast()).isEmpty(),
                "the final advisory pass-through must request the next prefix without centering or awarding the distant goal");
        var advanced=FrontierV3RouteNavigation.afterTransitHandoff(leg,start.offset(12,0,0)).orElseThrow();
        assertEquals(goal,advanced.goal());assertEquals(12,advanced.startIndex());
        assertFalse(last.stations().contains(target),"prefix exhaustion cannot submit the distant terminal goal to a local provider");
    }
    @Test void endpointSteeringKeepsItsAcceptedPathAfterVanillaStopWithoutRenewingTheStallClock() {
        var target = SurfaceAnchor.at(1, 68, 0);
        var accepted = new net.minecraft.world.level.pathfinder.Path(List.of(
                new net.minecraft.world.level.pathfinder.Node(0, 70, 0), new net.minecraft.world.level.pathfinder.Node(1, 69, 0)),
                new net.minecraft.core.BlockPos(1, 69, 0), true);
        accepted.setNextNodeIndex(accepted.getNodeCount());
        var position = new net.minecraft.world.phys.Vec3(1.1, 70, .5);
        var scope = new FrontierV3NavigationScope.ObservedWorld(new WorldBounds(-16, -16, 32, 32));
        // This checks the local progress state, without manufacturing a native
        // actuation permission or claiming that a real body has arrived.
        var control = new FrontierV3MinecraftGoalNavigation.Control(List.of(target), target, scope,
                LocalNavigationEnvelope.along(List.of(target), List.of(target)), Optional.empty(), null, 100, 90,
                position, accepted, 0, FrontierV3MinecraftGoalNavigation.FollowingWait.empty(), false, true);
        var settling = control.beginSettling(position).observed(null, null, position, 101);
        assertSame(accepted, settling.progressPath(), "navigation.stop cannot erase the endpoint needed by ordinary steering");
        assertEquals(90, settling.lastProgressAt(), "starting or refreshing alignment is not physical progress");
        var advanced = settling.observed(null, null, new net.minecraft.world.phys.Vec3(1.4, 69, .5), 102);
        assertEquals(102, advanced.lastProgressAt(), "real centering can advance after the path distance has reached zero");
        assertEquals(102, advanced.observed(null, null, new net.minecraft.world.phys.Vec3(1.4, 69, .5), 300).lastProgressAt());
        assertSame(accepted, advanced.progressPath());
    }

    @Test void anOwnedRefusalCannotBeTransferredAcrossBodyProfilesOrGoalRevisions() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:owned-refusal"), 140);
        var geometry = FrontierWorldState.initial(bootstrap);
        var settlement = bootstrap.settlements().getFirst();
        var actor = settlement.residents().getFirst().id();
        var controller = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, settlement.id());
        var authority = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor);
        var request = new ResidentAuthorityChange.Acquire(authority,
                new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("claim:refusal"),
                        ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = new ResidentAuthorityState.Grant(request, request.successor());
        var origin = SurfaceAnchor.at(0, 63, 0); var target = origin.offset(2, 0, 0);
        var order = new MovementOrder(grant.execution().activityOwnerId(), actor, 0, 1,
                List.of(target), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var revised = new MovementOrder(order.ownerId(), order.actorId(), 0, 2, List.of(target),
                order.capability(), order.arrivalPolicy());
        var changedGeometry = new NavigationGeometryObserved(geometry.navigationGeometry().revision(),
                Map.of(target.support().offset(0, 1, 0), NavigationObservation.known(NavigationCell.SOLID)))
                .apply(geometry, NavigationGeometryObserved.OWNER);
        assertFalse(KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, changedGeometry));
        var replacement = new ResidentAuthorityChange.Acquire(authority,
                new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 2), 1, Optional.of(grant.execution()),
                request.activity(), ResidentAuthorityChange.Admission.REPLACE, Optional.empty());
        var newGrant = new ResidentAuthorityState.Grant(replacement, replacement.successor());
        for (var failure : List.of(PedestrianRouteResult.Status.NO_PATH, PedestrianRouteResult.Status.FORECAST_EXHAUSTED)) {
            var refusal = new FrontierV3OwnedRouteRejection(grant, order, origin, UnitNavigationProfile.VILLAGER,
                    geometry, failure, Optional.empty());
            assertTrue(refusal.matches(grant, order, origin, UnitNavigationProfile.VILLAGER, geometry, Optional.empty()));
            assertEquals(failure, refusal.failure());
            assertFalse(refusal.matches(grant, revised, origin, UnitNavigationProfile.VILLAGER, geometry, Optional.empty()));
            assertFalse(refusal.matches(grant, order, target, UnitNavigationProfile.VILLAGER, geometry, Optional.empty()));
            assertFalse(refusal.matches(grant, order, origin, UnitNavigationProfile.DONKEY, geometry, Optional.empty()));
            assertFalse(refusal.matches(grant, order, origin, UnitNavigationProfile.VILLAGER, changedGeometry, Optional.empty()));
            assertFalse(refusal.matches(newGrant, order, origin, UnitNavigationProfile.VILLAGER, geometry, Optional.empty()));
        }
    }

    @Test void movementWaitCannotFollowAReplacementBodyOrActivityGeneration() {
        var actor = new SubjectId("resident:wait-key"); var world = new WorldId("test:movement-wait");
        var execution = new ActorExecutionId(actor, ActorActivityKind.PRODUCTION, new SubjectId("work:one"), 1);
        var body = new ActorBodyId(actor, 1); var captured = new ActorActuationId(body, execution);
        var order = new MovementOrder(execution.activityOwnerId(), actor, 2, 1, List.of(SurfaceAnchor.at(20, 63, 0)),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var key = FrontierV3ResidentNavigation.movementKey(world, captured, order);
        assertEquals(key, FrontierV3ResidentNavigation.movementKey(world, captured, order));
        assertNotEquals(key, FrontierV3ResidentNavigation.movementKey(world, new ActorActuationId(new ActorBodyId(actor, 2), execution), order));
        assertNotEquals(key, FrontierV3ResidentNavigation.movementKey(world, new ActorActuationId(body,
                new ActorExecutionId(actor, execution.activityKind(), execution.activityOwnerId(), 2)), order));
        assertNotEquals(key, FrontierV3ResidentNavigation.movementKey(new WorldId("test:another-world"), captured, order));
    }

}
