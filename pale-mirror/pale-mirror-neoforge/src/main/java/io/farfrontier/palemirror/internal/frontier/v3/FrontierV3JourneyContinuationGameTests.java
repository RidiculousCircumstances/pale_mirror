package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.api.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** A single admitted command must progress without another economic review. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3JourneyContinuationGameTests {
    private FrontierV3JourneyContinuationGameTests() { }

    @GameTest(batch = "pm-frontier-v3-scene-native-continuations", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 360)
    public static void retainedJourneyRetriesTrafficAndCrossesLocalLegsWithoutOwnerPolling(GameTestHelper helper) {
        var level = helper.getLevel(); var route = new ArrayList<SurfaceAnchor>();
        for (int x = 3; x <= 29; x++) {
            var floor = helper.absolutePos(new BlockPos(x, 30, 5));
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
            for (int y = 1; y <= 3; y++) level.setBlock(floor.above(y), Blocks.AIR.defaultBlockState(), 3);
            route.add(SurfaceAnchor.at(floor.getX(), floor.getY(), floor.getZ()));
        }
        var worker = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(3.5, 31, 5.5));
        var blocker = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(6.5, 31, 5.5));
        blocker.setNoGravity(true);
        var current = new AtomicBoolean(true);
        var scope = new FrontierV3NavigationScope.Restricted(new LocalNavigationEnvelope(
                route.stream().map(SurfaceAnchor::support).collect(java.util.stream.Collectors.toSet())));
        var fixture = fixture(worker, route.getFirst(), route.getLast(), current, "journey");
        var goal = new FrontierV3GoalNavigation.Goal(List.of(route.getLast()), TraversalCapability.PEDESTRIAN,
                scope, Optional.of(fixture.order()), route);
        var started = new AtomicBoolean(); var traffic = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (!started.getAndSet(true)) FrontierV3GoalNavigation.pursue(level, worker, goal, fixture.actuation());
            FrontierV3GoalNavigation.advanceAtEntityBoundary(worker); worker.aiStep();
            traffic.compareAndSet(false, FrontierV3MinecraftGoalNavigation.observation(worker).status().equals("TRAFFIC_BLOCKED"));
            if (FrontierV3SemanticMovement.arrived(level, worker, route.getLast())) {
                helper.assertTrue(traffic.get(), "the actual occupied corridor must first refuse movement");
                FrontierV3GoalNavigation.stop(worker, fixture.actuation()); worker.discard(); blocker.discard(); helper.succeed();
            }
        });
        helper.runAtTickTime(40, blocker::discard);
        helper.runAtTickTime(345, () -> helper.fail("retained journey did not finish after passage cleared: "
                + worker.position() + ";" + FrontierV3MinecraftGoalNavigation.observation(worker)));
    }

    @GameTest(batch = "pm-frontier-v3-scene-native-continuations", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 80)
    public static void waitingJourneyCannotReviveAfterItsPermissionIsRetired(GameTestHelper helper) {
        var level = helper.getLevel(); var supports = new HashSet<BlockPosition>();
        for (int x = 3; x <= 8; x++) {
            var floor = helper.absolutePos(new BlockPos(x, 30, 5));
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
            for (int y = 1; y <= 3; y++) level.setBlock(floor.above(y), Blocks.AIR.defaultBlockState(), 3);
            supports.add(new BlockPosition(floor.getX(), floor.getY(), floor.getZ()));
        }
        var worker = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(3.5, 31, 5.5));
        var blocker = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(8.5, 31, 5.5)); blocker.setNoGravity(true);
        var current = new AtomicBoolean(true); var target = helper.absolutePos(new BlockPos(8, 30, 5));
        var destination = SurfaceAnchor.at(target.getX(), target.getY(), target.getZ());
        var start = helper.absolutePos(new BlockPos(3, 30, 5));
        var fixture = fixture(worker, SurfaceAnchor.at(start.getX(), start.getY(), start.getZ()), destination, current, "retired");
        var goal = new FrontierV3GoalNavigation.Goal(List.of(destination), TraversalCapability.PEDESTRIAN,
                new FrontierV3NavigationScope.Restricted(new LocalNavigationEnvelope(supports)), Optional.of(fixture.order()), List.of());
        helper.runAtTickTime(1, () -> FrontierV3GoalNavigation.pursue(level, worker, goal, fixture.actuation()));
        helper.onEachTick(() -> { FrontierV3GoalNavigation.advanceAtEntityBoundary(worker); worker.aiStep(); });
        helper.runAtTickTime(25, () -> { current.set(false); blocker.discard(); });
        helper.runAtTickTime(65, () -> {
            helper.assertTrue(worker.getX() < target.getX() - 2 && !FrontierV3GoalNavigation.controls(worker),
                    "clearing an obstacle cannot revive a retired command");
            FrontierV3GoalNavigation.retireIncarnation(worker, fixture.actuation().id().body()); worker.discard(); helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-native-continuations", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void expiredCourtesyCheckpointRefusesMovementWithoutStoppingTheWorld(GameTestHelper helper) {
        var level = helper.getLevel(); var floor = helper.absolutePos(new BlockPos(3, 30, 5));
        level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
        for (int y = 1; y <= 3; y++) level.setBlock(floor.above(y), Blocks.AIR.defaultBlockState(), 3);
        var worker = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(3.5, 31, 5.5));
        var origin = SurfaceAnchor.at(floor.getX(), floor.getY(), floor.getZ());
        var current = new AtomicBoolean(true); var fixture = fixture(worker, origin, origin, current, "expired-courtesy");
        current.set(false); // The independently published activity changed after its body was captured.
        var result = FrontierV3GoalNavigation.pursueCourtesy(level, worker,
                FrontierV3GoalNavigation.Goal.station(origin, new FrontierV3NavigationScope.ObservedWorld(new WorldBounds(
                        floor.getX() - 4, floor.getZ() - 4, 9, 9))), fixture.actuation());
        helper.assertTrue(result.status() == FrontierV3GoalNavigation.Status.AMBIGUOUS && !FrontierV3GoalNavigation.controls(worker),
                "an expired optional clearance must neither throw nor start native steering");
        worker.discard(); helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-scene-native-continuations", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 40)
    public static void courtesyExecutionKeepsAncestorObstaclesWhenAnotherPedestrianBlocksItsDetour(GameTestHelper helper) {
        var level = helper.getLevel(); var supports = new HashSet<BlockPosition>();
        for (int x = 3; x <= 8; x++) for (int z = 5; z <= 6; z++) {
            var floor = helper.absolutePos(new BlockPos(x, 30, z));
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
            for (int y = 1; y <= 3; y++) level.setBlock(floor.above(y), Blocks.AIR.defaultBlockState(), 3);
            supports.add(new BlockPosition(floor.getX(), floor.getY(), floor.getZ()));
        }
        var actor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(3.5, 31, 5.5));
        var parent = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(5.5, 31, 5.5));
        var peer = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(5.5, 31, 6.5));
        var scope = new FrontierV3NavigationScope.Restricted(new LocalNavigationEnvelope(supports));
        helper.runAfterDelay(1, () -> {
            var query = FrontierV3PedestrianTraffic.query(level, actor, helper.absolutePos(new BlockPos(8, 31, 5)), scope,
                    Optional.of(UnitNavigationProfile.VILLAGER), PedestrianTraversalPolicy.ORDINARY, false,
                    FrontierV3NativePathPreparations.Purpose.MOVEMENT, List.of(parent.getBoundingBox()));
            helper.assertTrue(query.trafficBlocked(level, scope), "the only detour still needs the sibling to move: " + query);
            helper.assertTrue(query.blockers().stream().anyMatch(value -> value.id().equals(peer.getUUID()))
                    && query.blockers().stream().noneMatch(value -> value.id().equals(parent.getUUID())),
                    "execution must request the negotiable sibling, never the ancestor already waiting for it: " + query);
            actor.discard(); parent.discard(); peer.discard(); helper.succeed();
        });
    }

    private record Fixture(MovementOrder order, FrontierV3ActorActuation actuation) { }
    private static Fixture fixture(Mob worker, SurfaceAnchor start, SurfaceAnchor target, AtomicBoolean current, String name) {
        var world = new WorldId("test:native-journey"); var actor = new SubjectId("resident:" + name);
        var execution = new ActorExecutionId(actor, ActorActivityKind.MEAL, new SubjectId("claim:" + name), 1);
        var id = new ActorBodyId(actor, 1); worker.setUUID(ActorBodyId.entityId(world, actor));
        FrontierV3ActorCarrierComposition.stamp(worker, new FrontierV3ActorCarrierComposition.Declaration(actor, ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, worker.getUUID(),
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0, 1));
        var prepared = FencedRecoveryBinding.prepared(ActorBodyId.recoveryBindingId(actor), FencedRecoveryAsset.BODY, actor, 0, 1, true);
        var binding = FencedRecoveryState.empty().prepare(prepared).running(prepared.bindingId(), 1).current().get(prepared.bindingId());
        var facts = new ActorActuationFacts(world, actor, ActorLocation.standingOn(start, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                Optional.of(binding), Optional.of(execution), true);
        var order = new MovementOrder(execution.activityOwnerId(), actor, 1, 1, List.of(target), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var navigation = new FrontierV3ActuationNavigation() {
            public boolean permitsMovement(MovementOrder candidate) { return false; }
            public boolean permitsActivityGoal(MovementOrder candidate) { return current.get() && order.equals(candidate); }
            public PedestrianTraversalPolicy traversal() { return PedestrianTraversalPolicy.ORDINARY; }
            public Optional<TravelPace> pace() { return Optional.empty(); }
            public boolean permitsCourtesy() { return false; }
            public void requireWaiting(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, ActorActuationId captured) { throw new IllegalArgumentException("no service claim"); }
            public KnownPedestrianRouteKnowledge waitingKnowledge(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, SurfaceAnchor origin) { throw new IllegalArgumentException("no service claim"); }
            public Optional<KnownPedestrianRouteKnowledge> movementKnowledge(MovementOrder candidate) { return Optional.empty(); }
            public Optional<KnownPedestrianRouteKnowledge> activityKnowledge(MovementOrder candidate) { return Optional.empty(); }
        };
        var read = new FrontierV3ActorActuation.Read(facts, navigation);
        return new Fixture(order, FrontierV3ActorActuation.capture(read, worker, execution, () -> current.get() ? Optional.of(read) : Optional.empty()));
    }
}
