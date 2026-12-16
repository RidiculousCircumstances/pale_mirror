package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FrontierV3NavigationScopeTest {

    private static FrontierWorldState tradeReview(FrontierWorldState state, SubjectId party, long tick) {
        var market = ((io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.ReconsiderationRequested)
                io.farfrontier.palemirror.frontier.v3.process.GoodsParticipantWakeup.party(
                        state, party, "service-wait-fixture", tick - 1).getFirst().payload()).action();
        // Review publishes consent; its ordinary opportunity successor admits transport.
        for (var phase : List.of(io.farfrontier.palemirror.frontier.v3.process.GoodsParticipantProcess.review(party, tick), market)) {
            for (var proposed : io.farfrontier.palemirror.frontier.v3.process.GoodsParticipantProcess.plan(state,
                    phase,
                    new io.farfrontier.palemirror.frontier.v3.api.SimInstant(tick))) {
                if (proposed.payload() instanceof io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect) continue;
                var event = new io.farfrontier.palemirror.frontier.v3.api.FrontierEvent(1,
                        new io.farfrontier.palemirror.frontier.v3.api.EventId("event:service-wait-test"),
                        new io.farfrontier.palemirror.frontier.v3.api.TransactionId("transaction:service-wait-test"),
                        state.bootstrap().worldId(), new io.farfrontier.palemirror.frontier.v3.api.Revision(1),
                        new io.farfrontier.palemirror.frontier.v3.api.SimInstant(tick), proposed.subject(),
                        io.farfrontier.palemirror.frontier.v3.api.CauseChain.root(
                                new io.farfrontier.palemirror.frontier.v3.api.CommandId("command:service-wait-test")), proposed.payload());
                state = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.reduce(state, event);
            }
        }
        return state;
    }

    @Test void busyServiceRestrictsOnlyEntryNotTheWholeApproachOrItsDetours() {
        var start = SurfaceAnchor.at(1, 63, 1);
        var waiting = SurfaceAnchor.at(4, 63, 1);
        var station = SurfaceAnchor.at(5, 63, 1);
        var boundary = new ServiceAccessBoundary(java.util.Set.of(station));
        var exit = SurfaceAnchor.at(4, 63, 2);
        var point = new ServiceAccessPoint(new SubjectId("test:facility"), new SubjectId("test:settlement"),
                station, boundary, List.of(waiting), java.util.Set.of(exit));
        var bounds = new WorldBounds(0, 0, 10, 10);
        var order = new MovementOrder(new SubjectId("test:owner"), new SubjectId("test:visitor"), 1, 7L,
                List.of(waiting), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var goal = FrontierV3ServiceApproachNavigation.waitingGoal(point, waiting, bounds, order);
        assertEquals(List.of(waiting), goal.legalStations());
        assertTrue(goal.routeHint().isEmpty(), "waiting must not reuse every visitor's same ingress prefix");
        assertTrue(goal.scope().permits(start.support()));
        assertTrue(goal.scope().permits(new BlockPosition(3, 63, 3)));
        assertFalse(goal.scope().permits(station.support()));
        assertFalse(goal.scope().permits(new BlockPosition(-1, 63, 1)));
        assertEquals(order, goal.order().orElseThrow(), "waiting retains exact execution order for native continuation");
        assertThrows(IllegalArgumentException.class,
                () -> FrontierV3ServiceApproachNavigation.waitingGoal(point, waiting, bounds,
                    new MovementOrder(order.ownerId(), order.actorId(), 1, 7L, List.of(start),
                        TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION)),
                "a waiting order cannot name a different destination");
        assertThrows(IllegalArgumentException.class,
                () -> FrontierV3ServiceApproachNavigation.waitingGoal(point, exit, bounds, order), "egress is not parking");
        assertThrows(IllegalArgumentException.class,
                () -> FrontierV3ServiceApproachNavigation.waitingGoal(point, station, bounds, order), "service needs admission");
        assertThrows(IllegalArgumentException.class,
                () -> FrontierV3ServiceApproachNavigation.waitingGoal(point, start, bounds, order), "undeclared positions cannot become waiting targets");
    }
    @Test void aFarVisitorKeepsItsOwnRouteButBranchesToItsBufferBeforeTheServiceThroat() {
        var station = SurfaceAnchor.at(90, 63, 1);
        var waiting = SurfaceAnchor.at(87, 63, 5);
        var boundary = new ServiceAccessBoundary(java.util.Set.of(station));
        var point = new ServiceAccessPoint(new SubjectId("test:remote-facility"), new SubjectId("test:remote-home"),
                station, boundary, List.of(waiting), java.util.Set.of(SurfaceAnchor.at(89, 63, 1)));
        var order = new MovementOrder(new SubjectId("test:waiting-owner"), new SubjectId("test:far-visitor"), 1, 7,
                List.of(waiting), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var approach = java.util.stream.IntStream.rangeClosed(1, 90).mapToObj(x -> SurfaceAnchor.at(x, 63, 1)).toList();
        var goal = FrontierV3ServiceApproachNavigation.waitingGoal(point, waiting, new WorldBounds(0, 0, 100, 100), order, approach);
        assertEquals(approach.getFirst(), goal.routeHint().getFirst());
        assertEquals(waiting, goal.routeHint().getLast());
        assertEquals(List.of(waiting), goal.legalStations(), "temporary staging never becomes service admission");
        assertEquals(order, goal.order().orElseThrow());
        assertTrue(goal.routeHint().stream().allMatch(surface -> goal.scope().permits(surface.support())));
        assertFalse(goal.routeHint().contains(station));
        assertTrue(goal.routeHint().get(goal.routeHint().size() - 2).x() < 89,
                "each visitor branches to its own pocket before the common entry/egress");
    }

    @Test void progressAlongADetourCanIncreaseStraightLineDistanceToTheGoal() {
        var nodes = List.of(new net.minecraft.world.level.pathfinder.Node(2, 64, 4),
                new net.minecraft.world.level.pathfinder.Node(6, 64, 4),
                new net.minecraft.world.level.pathfinder.Node(6, 64, 1));
        var path = new net.minecraft.world.level.pathfinder.Path(nodes, new net.minecraft.core.BlockPos(6, 64, 1), true);
        var before = new net.minecraft.world.phys.Vec3(2.5D, 64, 1.5D);
        var after = new net.minecraft.world.phys.Vec3(2.5D, 64, 2.5D);
        SurfaceAnchor target = SurfaceAnchor.at(6, 63, 1);
        assertTrue(FrontierV3MinecraftGoalNavigation.goalDistance(after, target)
                > FrontierV3MinecraftGoalNavigation.goalDistance(before, target));
        assertTrue(FrontierV3MinecraftGoalNavigation.remainingDistance(path, after)
                < FrontierV3MinecraftGoalNavigation.remainingDistance(path, before));
    }
    @Test void observedWorldRestrictionIsNotAnInflatedKnownRouteStripe() {
        var scope = new FrontierV3NavigationScope.ObservedWorld(new WorldBounds(0, 0, 20, 20));
        assertTrue(scope.permits(new BlockPosition(10, 63, 10)));
        assertFalse(scope.permits(new BlockPosition(20, 63, 10)));
        var restricted = new FrontierV3NavigationScope.Restricted(LocalNavigationEnvelope.around(
                SurfaceAnchor.at(1, 63, 1).standingBody(), SurfaceAnchor.at(2, 63, 1).standingBody()));
        assertFalse(restricted.permits(new BlockPosition(10, 63, 10)));
    }

    @Test void hintCannotReplaceTheDeclaredDestinationOrEscapeHardBounds() {
        SurfaceAnchor target = SurfaceAnchor.at(6, 63, 2);
        var order = new MovementOrder(new SubjectId("test:owner"), new SubjectId("test:actor"), 0, 1,
                List.of(target), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        WorldBounds bounds = new WorldBounds(0, 0, 10, 10);
        assertThrows(IllegalArgumentException.class, () -> FrontierV3GoalNavigation.Goal.routed(order,
                List.of(SurfaceAnchor.at(5, 63, 2)), bounds));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3GoalNavigation.Goal.routed(order,
                List.of(SurfaceAnchor.at(-1, 63, 2), target), bounds));
        var accepted = FrontierV3GoalNavigation.Goal.routed(order, List.of(), bounds);
        assertEquals(order, accepted.order().orElseThrow());
        assertEquals(List.of(target), accepted.legalStations());
        assertEquals(ResourceSiteHarvestNavigationBlock.Reason.SEARCH_BUDGET_EXHAUSTED,
                ResourceSiteHarvestNavigationBlock.Reason.requireWireTag(11));
    }
}
