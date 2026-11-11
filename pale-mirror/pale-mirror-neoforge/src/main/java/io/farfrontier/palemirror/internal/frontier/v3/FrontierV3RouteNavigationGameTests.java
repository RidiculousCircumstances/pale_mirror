package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.LocalNavigationEnvelope;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.TraversalCapability;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.stream.IntStream;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.Optional;

/** Real Minecraft candidates discriminate a route hint from a hard task restriction. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3RouteNavigationGameTests {
    private FrontierV3RouteNavigationGameTests() { }

    @GameTest(batch = "pm-frontier-v3-scene-native-continuations", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 500)
    public static void crowdedPassagePropagatesAnAcyclicYieldUntilTheOriginalBodyActuallyPasses(GameTestHelper helper) {
        cooperativePassage(helper, false);
    }

    @GameTest(batch = "pm-frontier-v3-scene-native-continuations", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 500)
    public static void retiringTheOriginalCommandRevokesEveryDependentYield(GameTestHelper helper) {
        cooperativePassage(helper, true);
    }

    private static void cooperativePassage(GameTestHelper helper, boolean retire) {
        var level = helper.getLevel(); var zero = helper.absolutePos(BlockPos.ZERO);
        var open = java.util.Set.of(new BlockPos(2, 0, 3), new BlockPos(3, 0, 3), new BlockPos(4, 0, 3),
                new BlockPos(3, 0, 2), new BlockPos(3, 0, 1), new BlockPos(4, 0, 1));
        for (int x = 1; x <= 7; x++) for (int z = 1; z <= 7; z++) {
            helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            for (int y = 1; y <= 3; y++) helper.setBlock(new BlockPos(x, y, z),
                    open.contains(new BlockPos(x, 0, z)) ? Blocks.AIR : Blocks.STONE);
        }
        var original = FrontierBootstrapper.create(new io.farfrontier.palemirror.frontier.v3.api.WorldId(
                retire ? "frontier:native-yield-retired" : "frontier:native-yield-complete"), 41L);
        var nominal = SurfaceAnchor.at(original.bounds().minX() + 16, original.terrain().baselineSupportY(), original.bounds().minZ() + 16);
        var state = FrontierWorldState.initial(FrontierV3AmbientPhysicsGameTests.translatedBootstrap(original,
                zero.getX() - nominal.x(), zero.getY() - nominal.y(), zero.getZ() - nominal.z()));
        var facts = new java.util.LinkedHashMap<io.farfrontier.palemirror.frontier.v3.model.BlockPosition,
                io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation>();
        for (int x = 1; x <= 7; x++) for (int z = 1; z <= 7; z++) for (int y = 0; y <= 4; y++) {
            var p = helper.absolutePos(new BlockPos(x, y, z));
            var at = new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(p.getX(), p.getY(), p.getZ());
            facts.put(at, FrontierV3NavigationShapes.capture(level, at));
        }
        state = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryObserved(0, facts)
                .apply(state, io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryObserved.OWNER);
        var actors = state.bootstrap().settlements().getFirst().residents().stream().limit(3).map(Resident::id).toList();
        var starts = List.of(new BlockPos(2, 0, 3), new BlockPos(3, 0, 3), new BlockPos(3, 0, 2));
        for (int i = 0; i < actors.size(); i++) {
            var id = actors.get(i); var p = helper.absolutePos(starts.get(i));
            state = state.withActorBody(id, SurfaceAnchor.at(p.getX(), p.getY(), p.getZ()).standingBody());
            var execution = state.actorExecutions().next(id, ActorActivityKind.PRESENCE, id);
            state = ActorExecutionComposition.LIFECYCLE.prepareVacant(state, execution).commit(state, FrontierWorldStateUpdate.begin());
            state = ActorBodyAuthority.demand(state, id);
            state = ActorBodyAuthority.running(state, ActorBodyAuthority.current(state, id));
        }
        var base = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(
                state.bootstrap().worldId(), state.bootstrap().seed());
        var configuration = new io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration<>(
                base.worldId(), state, base.initialInstant(), base.commandPlanner(), base.scheduledPlanner(), base.reducer(),
                new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec(state.bootstrap()), base.projectionMapper(),
                base.limits(), List.of(), base.transactionCommitter(), base.stateValidator(), base.executionMetrics());
        var runtime = FrontierV3ServerRuntime.start(configuration, new CourtesyFixtureStore(), 10_000);
        var workers = new java.util.ArrayList<Villager>();
        var permissions = new java.util.ArrayList<FrontierV3ActorActuation>();
        for (var id : actors) {
            var body = ActorBodyAuthority.current(state, id); var location = state.actorLocations().get(id);
            var worker = EntityType.VILLAGER.create(level); if (worker == null) throw new IllegalStateException("missing fixture body");
            worker.setUUID(ActorBodyId.entityId(state.bootstrap().worldId(), id));
            FrontierV3ActorCarrierComposition.stamp(worker, FrontierV3ActorCarrierComposition.fromCanonical(state, id,
                    ActorKind.RESIDENT, FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, worker.getUUID(),
                    FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0L, body.physicalEpoch()));
            var point = FrontierV3SemanticMovement.point(level, location.supportingSurface());
            worker.setPos(point.x, point.y, point.z); worker.setNoAi(true);
            helper.assertTrue(level.addFreshEntity(worker), "fixture admits the exact canonical body");
            workers.add(worker); permissions.add(FrontierV3ActorActuation.capture(state, worker,
                    state.actorExecutions().actors().get(id).current().orElseThrow(), runtime::decodedState));
        }
        var goal = anchor(helper, 4, 3);
        var demand = FrontierV3GoalNavigation.Goal.station(goal, new FrontierV3NavigationScope.ObservedWorld(state.bootstrap().bounds()));
        var chained = new java.util.concurrent.atomic.AtomicBoolean();
        var freshPassage = new java.util.concurrent.atomic.AtomicBoolean();
        helper.runAtTickTime(460,()->{if(!chained.get())helper.fail("no chained passage: "+workers.stream()
                .map(worker->worker.position()+" "+FrontierV3MinecraftGoalNavigation.observation(worker)
                        +" "+FrontierV3NativePathPreparations.describe(worker)).toList());});
        helper.onEachTick(() -> {
            FrontierV3GoalNavigation.pursue(level, workers.getFirst(), demand, permissions.getFirst());
            FrontierV3PedestrianCourtesy.tick(level, runtime);
            for (var worker : workers) { FrontierV3GoalNavigation.advanceAtEntityBoundary(worker); worker.aiStep(); }
            if (FrontierV3PedestrianCourtesy.requestFor(workers.get(2)).filter(r -> !r.ancestors().isEmpty()).isPresent()) chained.set(true);
            if (chained.get() && !freshPassage.get()) {
                var parent = FrontierV3PedestrianCourtesy.requestFor(workers.get(1)).orElseThrow();
                helper.assertTrue(FrontierV3MinecraftGoalNavigation.acceptedPath(workers.getFirst(), parent.demand()) == null,
                        "the root still waits for physical passage, rather than an accepted path");
                var obstruction = parent.blockers().stream().filter(b -> b.entity().equals(workers.get(1).getUUID())).findFirst().orElseThrow();
                var claim = new FrontierV3CourtesyPassage.Claim(parent, obstruction);
                var observation = claim.observe(level, new FrontierV3CourtesyPassage.Hold(java.util.OptionalLong.of(
                        level.getGameTime() - FrontierV3CourtesyPassage.MAX_UNOBSERVED_TICKS - 1)));
                helper.assertTrue(observation.status() == FrontierV3CourtesyPassage.Status.WAITING
                        && observation.hold().unobservedSince().isEmpty(),
                        "fresh native obstruction proof clears missing-evidence age without moving a body");
                freshPassage.set(true);
            }
            for (int i = 0; i < workers.size(); i++) for (int j = i + 1; j < workers.size(); j++)
                helper.assertTrue(!workers.get(i).getBoundingBox().deflate(.01).intersects(workers.get(j).getBoundingBox()),
                        "yield dependencies cannot authorize body overlap: pair=" + i + "," + j
                                + " at=" + level.getGameTime() + " first=" + workers.get(i).position()
                                + " second=" + workers.get(j).position());
            if (retire && chained.get()) {
                FrontierV3GoalNavigation.stop(workers.getFirst(), permissions.getFirst());
                FrontierV3PedestrianCourtesy.tick(level, runtime);
                helper.assertTrue(!FrontierV3PedestrianCourtesy.active(workers.get(1))
                        && !FrontierV3PedestrianCourtesy.active(workers.get(2)), "retired root revokes all child permission");
            } else if (!FrontierV3SemanticMovement.arrived(level, workers.getFirst(), goal)) return;
            helper.assertTrue(chained.get(), "the trapped first blocker must ask the second body to free the side passage");
            helper.assertTrue(freshPassage.get(), "an unresolved root keeps current native passage evidence");
            for (int i = 0; i < workers.size(); i++) {
                FrontierV3GoalNavigation.stop(workers.get(i), permissions.get(i)); workers.get(i).discard();
            }
            runtime.shutdown(); helper.succeed();
        });
    }

    private static final class CourtesyFixtureStore implements io.farfrontier.palemirror.frontier.v3.persistence.FrontierStore {
        private io.farfrontier.palemirror.frontier.v3.persistence.SnapshotRecord snapshot;
        public io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage recover(io.farfrontier.palemirror.frontier.v3.api.WorldId world) {
            return new io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage(world, Optional.ofNullable(snapshot), List.of());
        }
        public io.farfrontier.palemirror.frontier.v3.persistence.AppendReceipt append(
                io.farfrontier.palemirror.frontier.v3.kernel.TransactionRecord transaction,
                io.farfrontier.palemirror.frontier.v3.persistence.Durability durability) {
            return new io.farfrontier.palemirror.frontier.v3.persistence.AppendReceipt(transaction.id(), transaction.revision(), durability, transaction.revision().value());
        }
        public io.farfrontier.palemirror.frontier.v3.persistence.SnapshotReceipt installSnapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.SnapshotRecord value) {
            snapshot = value;
            return new io.farfrontier.palemirror.frontier.v3.persistence.SnapshotReceipt(value.checkpoint().revision(), value.coveredWalSequence());
        }
        public io.farfrontier.palemirror.frontier.v3.persistence.CompactionReceipt compact(
                io.farfrontier.palemirror.frontier.v3.api.WorldId world, io.farfrontier.palemirror.frontier.v3.api.Revision revision) {
            throw new UnsupportedOperationException("native courtesy fixture does not compact");
        }
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 110)
    public static void acceptedTerminalDescentLeavesTheRaisedFarmlandLipBeforeClaimingArrival(GameTestHelper helper) {
        terminalDescent(helper, Blocks.FARMLAND.defaultBlockState(), 1.9375D);
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 110)
    public static void acceptedTerminalDescentUsesTheActualPartialSupportHeight(GameTestHelper helper) {
        terminalDescent(helper, Blocks.STONE_SLAB.defaultBlockState(), 1.5D);
    }

    private static void terminalDescent(GameTestHelper helper, net.minecraft.world.level.block.state.BlockState upperLip,
                                         double physicalFeetY) {
        floor(helper); var level = helper.getLevel(); var target = anchor(helper, 4, 4);
        level.setBlock(helper.absolutePos(new BlockPos(4, 0, 4)), Blocks.FARMLAND.defaultBlockState(), 3);
        level.setBlock(helper.absolutePos(new BlockPos(4, 1, 5)), upperLip, 3);
        var actor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(4.5D, physicalFeetY, 4.83D));
        // A freshly spawned NoAI fixture has not acquired vanilla's footprint
        // support contact yet. Observe the real lip through native collision.
        actor.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0, -0.01D, 0));
        var feet = new BlockPos(target.x(), target.y() + 1, target.z());
        var accepted = new net.minecraft.world.level.pathfinder.Path(List.of(
                new net.minecraft.world.level.pathfinder.Node(feet.getX(), feet.getY() + 1, feet.getZ() + 1),
                new net.minecraft.world.level.pathfinder.Node(feet.getX(), feet.getY(), feet.getZ())), feet, true);
        accepted.setNextNodeIndex(accepted.getNodeCount());
        var scope = new FrontierV3NavigationScope.ObservedWorld(bounds(helper));
        var profile = io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER;
        helper.runAfterDelay(1, () -> {
            helper.assertTrue(!FrontierV3SemanticMovement.arrived(level, actor, target), "the raised lip is not lower-station arrival");
            var rejection = FrontierV3NativeStationAlignment.rejection(level, actor, target, accepted, scope, Optional.of(profile));
            helper.assertTrue(rejection.isEmpty(),
                    "the consumed final descent must still steer off its actual supporting lip: " + rejection
                            + ";body=" + actor.position() + ";target=" + FrontierV3SemanticMovement.point(level, target));
            helper.assertTrue(!FrontierV3NativeStationAlignment.safe(level, actor, target, accepted, scope, Optional.empty()),
                    "missing declared descent capability is not permission");
            var noDrop = new io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile(
                    profile.widthMicros(), profile.heightMicros(), profile.stepUpBlocks(), 0, profile.capabilities());
            helper.assertTrue(!FrontierV3NativeStationAlignment.safe(level, actor, target, accepted, scope, Optional.of(noDrop)),
                    "endpoint centering cannot increase the actor's declared drop");
            var unproven = new net.minecraft.world.level.pathfinder.Path(List.of(
                    new net.minecraft.world.level.pathfinder.Node(feet.getX(), feet.getY(), feet.getZ())), feet, true);
            helper.assertTrue(!FrontierV3NativeStationAlignment.safe(level, actor, target, unproven, scope, Optional.of(profile)),
                    "a nearby lower station alone does not prove a final descending edge");
            var lip = helper.absolutePos(new BlockPos(4, 1, 5));
            level.setBlock(lip, Blocks.AIR.defaultBlockState(), 3);
            helper.assertTrue(!FrontierV3NativeStationAlignment.safe(level, actor, target, accepted, scope, Optional.of(profile)),
                    "a body above a gap has no current supporting contact");
            level.setBlock(lip, upperLip, 3);
            level.setBlock(feet, Blocks.STONE.defaultBlockState(), 3);
            helper.assertTrue(!FrontierV3NativeStationAlignment.safe(level, actor, target, accepted, scope, Optional.of(profile)),
                    "actual endpoint obstruction still refuses descent");
            level.setBlock(feet, Blocks.AIR.defaultBlockState(), 3);
            var goal = FrontierV3GoalNavigation.Goal.routed(order(target), List.of(), bounds(helper));
            for (int turn = 0; turn < 180 && !FrontierV3SemanticMovement.arrived(level, actor, target); turn++) {
                FrontierV3GoalNavigation.pursueUnmodeled(level, actor, goal, profile);
                FrontierV3GoalNavigation.advanceAtEntityBoundary(actor); actor.aiStep();
            }
            helper.assertTrue(FrontierV3SemanticMovement.arrived(level, actor, target),
                    "ordinary physical movement must leave the lip and reach the lower contact: " + actor.position());
            FrontierV3GoalNavigation.stop(actor); actor.discard(); helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-native-continuations", templateNamespace = "pale_mirror_visuals",
            template = "test/navigation_frontier", timeoutTicks = 900)
    public static void ownedDistantWaitingDirectiveRefinesWithoutEnteringTheServiceBoundary(GameTestHelper helper) {
        var level = helper.getLevel(); var zero = helper.absolutePos(BlockPos.ZERO);
        for (int x = 0; x < 80; x++) for (int z = 0; z < 8; z++) {
            helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            for (int y = 1; y <= 3; y++) helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
        }
        var original = FrontierBootstrapper.create(new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:distant-native-wait"), 41L);
        var nominal = SurfaceAnchor.at(original.bounds().minX() + 16, original.terrain().baselineSupportY(), original.bounds().minZ() + 16);
        var state = FrontierWorldState.initial(FrontierV3AmbientPhysicsGameTests.translatedBootstrap(original,
                zero.getX() - nominal.x(), zero.getY() - nominal.y(), zero.getZ() - nominal.z()));
        var home = state.bootstrap().settlements().getFirst().id();
        var store = new SubjectId("container:distant-native-wait");
        var stationPos = helper.absolutePos(new BlockPos(74, 0, 4));
        var station = SurfaceAnchor.at(stationPos.getX(), stationPos.getY(), stationPos.getZ());
        var endpoint = new ShipmentEndpoint.Storage(home, store, station, Optional.empty(), station.offset(-3, 0, 0));
        var policy = new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE);
        state = new ResourceStorageDeclared(ContainerRecord.storage(store, home, 27, StorageBlockKind.CHEST, policy),
                station.support().offset(0, 1, 1)).apply(state, home);
        var pointId = ServiceBoundaryComposition.declaration(state, store).identity();
        var point = ServiceBoundaryComposition.geometry(state, pointId);
        var target = point.waitingSurfaces().stream().filter(s -> s.y() == zero.getY()
                && s.x() - zero.getX() > 56 && s.x() - zero.getX() < 79 && s.z() - zero.getZ() == 3).findFirst().orElseThrow();
        var actor = state.humanPopulation().residents().keySet().stream().sorted().findFirst().orElseThrow();
        var execution = state.actorExecutions().next(actor, ActorActivityKind.PRESENCE, actor);
        state = ActorExecutionComposition.LIFECYCLE.prepareVacant(state, execution).commit(state, FrontierWorldStateUpdate.begin());
        var origin = SurfaceAnchor.at(zero.getX() + 1, zero.getY(), zero.getZ() + 3);
        state = state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(ImmutableLookupMap.withEntry(
                state.actorLocations(), actor, state.actorLocations().get(actor).withBody(origin.standingBody()))));
        state = ActorBodyAuthority.demand(state, actor);
        var body = ActorBodyAuthority.current(state, actor); state = ActorBodyAuthority.running(state, body);
        var worker = EntityType.VILLAGER.create(level); if (worker == null) throw new IllegalStateException("missing fixture worker");
        worker.setUUID(ActorBodyId.entityId(state.bootstrap().worldId(), actor));
        FrontierV3ActorCarrierComposition.stamp(worker, FrontierV3ActorCarrierComposition.fromCanonical(state, actor,
                ActorKind.RESIDENT, FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, worker.getUUID(),
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0L, body.physicalEpoch()));
        worker.setPos(origin.x() + .5, origin.y() + 1, origin.z() + .5); worker.setNoAi(true);
        helper.assertTrue(level.addFreshEntity(worker), "fixture admits its exact retained body");
        var current = new java.util.concurrent.atomic.AtomicReference<>(Optional.of(state));
        var actuation = FrontierV3ActorActuation.capture(state, worker, execution, current::get);
        var order = new MovementOrder(execution.activityOwnerId(), actor, 1, execution.generation(), List.of(target),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.ANY_DECLARED_STATION);
        var goal = FrontierV3ServiceApproachNavigation.waitingGoal(point, List.of(target), state.bootstrap().bounds(), order);
        var directive = new FrontierV3ServiceApproachNavigation.WaitingDirective(pointId, goal);
        helper.runAtTickTime(860,()->{if(!FrontierV3SemanticMovement.arrived(level,worker,target))helper.fail(
                "unfinished owned wait: "+worker.position()+" target="+target+" "+FrontierV3MinecraftGoalNavigation.observation(worker)
                        +" "+FrontierV3NativePathPreparations.describe(worker));});
        helper.onEachTick(() -> {
            var result = FrontierV3GoalNavigation.pursueWaiting(level, worker, directive, actuation);
            helper.assertTrue(!result.reason().equals("route-knowledge-unavailable"), "distant staging retains explicit shared knowledge");
            FrontierV3GoalNavigation.advanceAtEntityBoundary(worker); worker.aiStep();
            helper.assertTrue(point.boundary().cleared(FrontierV3SurfaceObservation.observedBody(worker)), "staging cannot grant service entry");
            if (FrontierV3SemanticMovement.arrived(level, worker, target)) {
                helper.assertTrue(!FrontierV3SemanticMovement.arrived(level, worker, point.station()), "buffer arrival is not service arrival");
                FrontierV3GoalNavigation.stop(worker, actuation); worker.discard(); helper.succeed();
            }
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 110)
    public static void supportedMinorDescentCentersWithoutSweepingThroughItsOldFloor(GameTestHelper helper) {
        floor(helper); var level = helper.getLevel(); var target = anchor(helper, 4, 4);
        level.setBlock(helper.absolutePos(new BlockPos(4, 0, 4)), Blocks.DIRT_PATH.defaultBlockState(), 3);
        var actor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(4.25D, 1.0D, 4.37D));
        var feet = new BlockPos(target.x(), target.y() + 1, target.z());
        var accepted = new net.minecraft.world.level.pathfinder.Path(
                List.of(new net.minecraft.world.level.pathfinder.Node(feet.getX(), feet.getY(), feet.getZ())), feet, true);
        var scope = new FrontierV3NavigationScope.ObservedWorld(bounds(helper));
        helper.runAfterDelay(1, () -> {
            helper.assertTrue(!FrontierV3SemanticMovement.arrived(level, actor, target), "edge contact is not centred arrival");
            var rejection = FrontierV3NativeStationAlignment.rejection(level, actor, target, accepted, scope, Optional.empty());
            helper.assertTrue(rejection.isEmpty(), "full support to a one-sixteenth lower path is a legal native bridge: " + rejection);
            level.setBlock(feet, Blocks.STONE.defaultBlockState(), 3);
            helper.assertTrue(!FrontierV3NativeStationAlignment.safe(level, actor, target, accepted, scope, Optional.empty()),
                    "a real obstruction still refuses endpoint steering");
            level.setBlock(feet, Blocks.AIR.defaultBlockState(), 3);
            var goal = FrontierV3GoalNavigation.Goal.routed(order(target), List.of(target), bounds(helper));
            for (int turn = 0; turn < 180 && !FrontierV3SemanticMovement.arrived(level, actor, target); turn++) {
                FrontierV3GoalNavigation.pursue(level, actor, goal);
                FrontierV3GoalNavigation.advanceAtEntityBoundary(actor); actor.aiStep();
            }
            helper.assertTrue(FrontierV3SemanticMovement.arrived(level, actor, target),
                    "the ordinary navigator must physically complete the small descent: " + actor.position());
            FrontierV3GoalNavigation.stop(actor); actor.discard(); helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "pale_mirror_visuals",
            template = "test/navigation_frontier", timeoutTicks = 110)
    public static void incompleteNativePathApproachesWithoutCompletingAnUnreachableGoal(GameTestHelper helper) {
        var level = helper.getLevel();
        for (int x = 0; x < 80; x++) for (int z = 0; z < 8; z++) {
            level.setBlock(helper.absolutePos(new BlockPos(x, 0, z)), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(helper.absolutePos(new BlockPos(x, 1, z)), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(helper.absolutePos(new BlockPos(x, 2, z)), Blocks.AIR.defaultBlockState(), 3);
        }
        for (int z = 0; z < 8; z++) for (int y = 1; y <= 2; y++)
            level.setBlock(helper.absolutePos(new BlockPos(40, y, z)), Blocks.STONE.defaultBlockState(), 3);
        var actor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(1.5D, 1.0D, 3.5D));
        var target = anchor(helper, 74, 3);
        var goal = FrontierV3GoalNavigation.Goal.routed(order(target), List.of(), new WorldBounds(helper.absolutePos(BlockPos.ZERO).getX(), helper.absolutePos(BlockPos.ZERO).getZ(), 80, 8));
        helper.runAfterDelay(1, () -> {
            for (int turn = 0; turn < 600; turn++) {
                var result = FrontierV3GoalNavigation.pursue(level, actor, goal);
                helper.assertTrue(result.status() != FrontierV3GoalNavigation.Status.ARRIVED,
                        "a reachable prefix is not arrival beyond the closed wall");
                FrontierV3GoalNavigation.advanceAtEntityBoundary(actor); actor.aiStep();
            }
            helper.assertTrue(actor.getX() > helper.absolutePos(new BlockPos(2, 0, 3)).getX(),
                    "a verified native prefix must permit approach instead of freezing at departure: " + actor.position());
            helper.assertTrue(actor.getX() < helper.absolutePos(new BlockPos(40, 0, 3)).getX(),
                    "the approach must not cross an unbroken wall");
            level.setBlock(helper.absolutePos(new BlockPos(40, 1, 3)), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(helper.absolutePos(new BlockPos(40, 2, 3)), Blocks.AIR.defaultBlockState(), 3);
            helper.runAfterDelay(FrontierV3MinecraftGoalNavigation.retryIntervalTicks() + 1, () -> {
                for (int turn = 0; turn < 900 && !FrontierV3SemanticMovement.arrived(level, actor, target); turn++) {
                    FrontierV3GoalNavigation.pursue(level, actor, goal);
                    FrontierV3GoalNavigation.advanceAtEntityBoundary(actor); actor.aiStep();
                }
                helper.assertTrue(FrontierV3SemanticMovement.arrived(level, actor, target),
                        "opening the wall must let the same original order finish: " + actor.position());
                FrontierV3GoalNavigation.stop(actor); actor.discard(); helper.succeed();
            });
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 110)
    public static void wideBodyCentersFromAdjacentNativeEndpointWithoutFictionalArrival(GameTestHelper helper) {
        floor(helper); var level = helper.getLevel(); var target = anchor(helper, 4, 4);
        var animal = helper.spawnWithNoFreeWill(EntityType.DONKEY,
                new Vec3(4.7088D, 1.0D, 5.3651D));
        var goal = FrontierV3GoalNavigation.Goal.routed(order(target), List.of(target), bounds(helper));
        helper.runAfterDelay(1, () -> {
            helper.assertTrue(!FrontierV3SemanticMovement.arrived(level, animal, target), "native endpoint is not semantic arrival");
            for (int turn = 0; turn < 180 && !FrontierV3SemanticMovement.arrived(level, animal, target); turn++) {
                FrontierV3GoalNavigation.pursue(level, animal, goal);
                FrontierV3GoalNavigation.advanceAtEntityBoundary(animal); animal.aiStep();
            }
            helper.assertTrue(FrontierV3SemanticMovement.arrived(level, animal, target),
                    "wide body must actually enter and centre on its named support: " + animal.position());
            FrontierV3GoalNavigation.stop(animal); animal.discard(); helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 40)
    public static void widePedestrianObservesBlockerAtActualNativeNodeOffset(GameTestHelper helper) {
        floor(helper);
        var level = helper.getLevel();
        var animal = helper.spawnWithNoFreeWill(EntityType.DONKEY, new Vec3(2.5D, 1.0D, 3.5D));
        var occupant = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(3.5D, 1.0D, 4.65D));
        var target = anchor(helper, 5, 3);
        var scope = new FrontierV3NavigationScope.ObservedWorld(bounds(helper));
        helper.runAfterDelay(1, () -> {
            FrontierV3BodyObservation.refreshGroundContact(level, animal);
            var query = FrontierV3PedestrianTraffic.query(level, animal,
                    new BlockPos(target.x(), target.y() + 1, target.z()), scope);
            helper.assertTrue(query.blockers().stream().anyMatch(body -> body.id().equals(occupant.getUUID())),
                    "traffic must inspect the wide body's native-node offset, not the narrow station centre: " + query);
            helper.assertTrue(FrontierV3PhysicalPathPolicy.reject(level, query.path(), scope).isEmpty(),
                    "the same provider must find the available physical detour");
            animal.discard(); occupant.discard(); helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 110)
    public static void wideBodyCentersFromOverhangingRaisedApron(GameTestHelper helper) {
        floor(helper); var level = helper.getLevel();
        for (int x = 1; x <= 6; x++) for (int z = 1; z <= 6; z++)
            level.setBlock(helper.absolutePos(new BlockPos(x, 3, z)), Blocks.AIR.defaultBlockState(), 3);
        for (int x = 3; x <= 5; x++) for (int z = 2; z <= 4; z++)
            level.setBlock(helper.absolutePos(new BlockPos(x, 1, z)), Blocks.STONE.defaultBlockState(), 3);
        var support = helper.absolutePos(new BlockPos(4, 1, 4));
        var target = SurfaceAnchor.at(support.getX(), support.getY(), support.getZ());
        var animal = helper.spawnWithNoFreeWill(EntityType.DONKEY, new Vec3(4.7088D, 2.0D, 5.3651D));
        var goal = FrontierV3GoalNavigation.Goal.routed(order(target), List.of(target), bounds(helper));
        helper.runAfterDelay(1, () -> {
            helper.assertTrue(level.noCollision(animal, animal.getBoundingBox()), "fixture has actual body clearance");
            helper.assertTrue(level.getBlockState(BlockPos.containing(animal.getX(), animal.getY() - 0.000001D,
                    animal.getZ())).getCollisionShape(level, animal.blockPosition().below()).isEmpty(),
                    "the centre overhangs: this is not a flat-floor reproduction");
            helper.assertTrue(FrontierV3BodyObservation.hasDryContact(level, animal.getBoundingBox()),
                    "the physical footprint still contacts the raised apron");
            helper.assertTrue(!FrontierV3SemanticMovement.arrived(level, animal, target), "contact is not arrival");
            for (int turn = 0; turn < 180 && !FrontierV3SemanticMovement.arrived(level, animal, target); turn++) {
                FrontierV3GoalNavigation.pursue(level, animal, goal);
                FrontierV3GoalNavigation.advanceAtEntityBoundary(animal); animal.aiStep();
            }
            helper.assertTrue(FrontierV3SemanticMovement.arrived(level, animal, target),
                    "the same native provider must actually centre the supported wide body: " + animal.position()
                            + "; support=" + FrontierV3BodyObservation.capture(animal)
                            + "; navigation=" + FrontierV3MinecraftGoalNavigation.observation(animal)
                            + "; collisions=" + java.util.stream.StreamSupport.stream(level.getBlockCollisions(animal,
                            animal.getBoundingBox().expandTowards(FrontierV3SemanticMovement.point(level, target)
                            .subtract(animal.position())).deflate(0.000001D)).spliterator(), false).toList());
            FrontierV3GoalNavigation.stop(animal); animal.discard(); helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 110)
    public static void chestAnimalFollowsRaisedAdvisoryApronWithoutChangingItsGoal(GameTestHelper helper) {
        floor(helper);
        var level = helper.getLevel();
        for (int z = 1; z <= 6; z++) level.setBlock(helper.absolutePos(new BlockPos(3, 1, z)), Blocks.STONE.defaultBlockState(), 3);
        var animal = helper.spawnWithNoFreeWill(EntityType.DONKEY, new Vec3(3.5D, 2.0D, 2.5D));
        var start = helper.absolutePos(new BlockPos(3, 1, 2));
        var target = SurfaceAnchor.at(start.getX(), start.getY(), start.getZ() + 3);
        var hint = IntStream.rangeClosed(0, 3).mapToObj(offset ->
                SurfaceAnchor.at(start.getX(), start.getY(), start.getZ() + offset)).toList();
        var goal = FrontierV3GoalNavigation.Goal.routed(order(target), hint, bounds(helper));
        helper.runAfterDelay(1, () -> {
            for (int turn = 0; turn < 180 && !FrontierV3SemanticMovement.arrived(level, animal, target); turn++) {
                var result = FrontierV3GoalNavigation.pursue(level, animal, goal);
                helper.assertTrue(result.status() == FrontierV3GoalNavigation.Status.IN_PROGRESS,
                        "same pedestrian provider must support the actual animal footprint: " + result + "; body=" + animal.position());
                FrontierV3GoalNavigation.advanceAtEntityBoundary(animal);
                animal.aiStep();
            }
            helper.assertTrue(FrontierV3SemanticMovement.arrived(level, animal, target),
                    "the animal must physically reach the declared supported station: " + animal.position()
                            + "; target=" + target + "; support=" + FrontierV3BodyObservation.capture(animal)
                            + "; semantic=" + FrontierV3SemanticMovement.at(level, animal, target)
                            + "; nativeDone=" + animal.getNavigation().isDone()
                            + "; control=" + FrontierV3MinecraftGoalNavigation.observation(animal));
            FrontierV3GoalNavigation.stop(animal); animal.discard(); helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 40)
    public static void enclosedPedestrianReportsLivingBlockersAndReachabilityUsesTheSameTrafficPolicy(GameTestHelper helper) {
        floor(helper);
        var level = helper.getLevel();
        Villager actor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(3.5D, 1.0D, 3.5D));
        var occupants = List.of(
                helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(2.5D, 1.0D, 3.5D)),
                helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(4.5D, 1.0D, 3.5D)),
                helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(3.5D, 1.0D, 2.5D)),
                helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(3.5D, 1.0D, 4.5D)));
        SurfaceAnchor target = anchor(helper, 6, 3);
        var scope = new FrontierV3NavigationScope.ObservedWorld(bounds(helper));
        helper.runAfterDelay(1, () -> {
            actor.setOnGround(true);
            var query = FrontierV3PedestrianTraffic.query(level, actor,
                    new BlockPos(target.x(), target.y() + 1, target.z()), scope);
            helper.assertTrue(query.trafficBlocked(level, scope), "a clear terrain route must identify the living enclosure: "
                    + query + "; rejection=" + FrontierV3PhysicalPathPolicy.reject(level, query.path(), scope));
            helper.assertTrue(query.blockers().stream().anyMatch(blocker -> blocker.id().equals(occupants.get(1).getUUID())),
                    "the obstruction must retain the exact east-side blocker, not a generic no-path string");
            helper.assertFalse(FrontierV3GoalNavigation.canReach(level, actor, FrontierV3GoalNavigation.Goal.station(target, scope)),
                    "a prospective destination cannot ignore the occupants which execution will respect");
            // Negative discriminator: with bodies gone this is not a terrain failure.
            occupants.forEach(Villager::discard);
            helper.assertTrue(FrontierV3GoalNavigation.canReach(level, actor, FrontierV3GoalNavigation.Goal.station(target, scope)),
                    "the same goal must become reachable without a reconnect or terrain edit");
            actor.discard(); helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 110)
    public static void pedestrianDetoursAroundResidentWithoutChangingItsGoal(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos start = helper.absolutePos(new BlockPos(2, 0, 3));
        for (int x = 1; x <= 6; x++) for (int z = 1; z <= 6; z++) {
            BlockPos support = helper.absolutePos(new BlockPos(x, 0, z));
            level.setBlock(support, Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(support.above(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(support.above(2), Blocks.AIR.defaultBlockState(), 3);
        }
        Villager worker = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(2.5D, 1.0D, 3.5D));
        Villager occupant = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(4.5D, 1.0D, 3.5D));
        SurfaceAnchor from = SurfaceAnchor.at(start.getX(), start.getY(), start.getZ());
        SurfaceAnchor to = SurfaceAnchor.at(start.getX() + 3, start.getY(), start.getZ());
        var goal = new FrontierV3GoalNavigation.Goal(to,
                io.farfrontier.palemirror.frontier.v3.model.TraversalCapability.PEDESTRIAN,
                LocalNavigationEnvelope.around(from.standingBody(), to.standingBody()));
        helper.runAfterDelay(1, () -> {
            boolean detoured = false;
            for (int turn = 0; turn < 90 && !FrontierV3SemanticMovement.arrived(level, worker, to); turn++) {
                var result = FrontierV3GoalNavigation.pursue(level, worker, goal);
                helper.assertTrue(result.status() == FrontierV3GoalNavigation.Status.IN_PROGRESS,
                        "a resident is a transient physical obstacle, not an impossible task: " + result);
                FrontierV3GoalNavigation.advanceAtEntityBoundary(worker);
                worker.aiStep();
                if (Math.abs(worker.getZ() - (start.getZ() + .5D)) > .35D) detoured = true;
            }
            helper.assertTrue(detoured, "the native path must go around the resident's occupied body volume");
            helper.assertTrue(FrontierV3SemanticMovement.arrived(level, worker, to), "the same goal must be reached");
            FrontierV3GoalNavigation.stop(worker); worker.discard(); occupant.discard(); helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 100)
    public static void sharedGoalBypassesBlockedHintBeyondOldStripeWithoutFalseIntermediateArrival(GameTestHelper helper) {
        floor(helper);
        var level = helper.getLevel();
        for (int z = 0; z <= 3; z++) {
            BlockPos wall = helper.absolutePos(new BlockPos(3, 1, z));
            level.setBlock(wall, Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(wall.above(), Blocks.STONE.defaultBlockState(), 3);
        }
        Villager actor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(1.5D, 1.0D, 1.5D));
        List<SurfaceAnchor> hint = IntStream.rangeClosed(1, 6).mapToObj(x -> anchor(helper, x, 1)).toList();
        SurfaceAnchor target = hint.getLast();
        var order = order(target);
        var bounds = bounds(helper);
        var goal = FrontierV3GoalNavigation.Goal.routed(order, hint, bounds);
        helper.runAfterDelay(1, () -> {
            actor.setOnGround(true);
            var candidate = actor.getNavigation().createPath(new BlockPos(target.x(), target.y() + 1, target.z()), 0);
            helper.assertTrue(candidate != null && candidate.canReach(), "Minecraft must find the real building detour");
            var obsolete = new FrontierV3NavigationScope.Restricted(LocalNavigationEnvelope.localLeg(hint, target));
            helper.assertTrue(FrontierV3PhysicalPathPolicy.reject(level, candidate, obsolete).orElseThrow().reason()
                    == FrontierV3GoalNavigation.BlockReason.OFF_CONTRACT, "the old stripe must reject this exact candidate");
            helper.assertTrue(FrontierV3PhysicalPathPolicy.reject(level, candidate, goal.scope()).isEmpty(),
                    "shared physical policy must accept the loaded dry detour inside real world bounds");
            for (int turn = 0; turn < 180 && !FrontierV3SemanticMovement.arrived(level, actor, target); turn++) {
                var result = FrontierV3GoalNavigation.pursue(level, actor, goal);
                helper.assertTrue(result.status() == FrontierV3GoalNavigation.Status.IN_PROGRESS,
                        "a micro-waypoint must not complete the semantic order: " + result);
                FrontierV3GoalNavigation.advanceAtEntityBoundary(actor);
                actor.aiStep();
            }
            helper.assertTrue(FrontierV3SemanticMovement.arrived(level, actor, target),
                    "the same actor must reach the original final station: " + actor.position());
            helper.assertTrue(FrontierV3GoalNavigation.pursue(level, actor, goal).status()
                    == FrontierV3GoalNavigation.Status.ARRIVED, "only final physical arrival completes navigation");
            helper.assertTrue(actor.isNoAi(), "native task AI must not acquire activity ownership");
            FrontierV3GoalNavigation.stop(actor); actor.discard(); helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 100)
    public static void unchangedGoalResumesAfterPhysicalObstructionClearsWithoutReconnect(GameTestHelper helper) {
        floor(helper);
        var level = helper.getLevel();
        BlockPos start = helper.absolutePos(new BlockPos(2, 0, 2));
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            if (x == 0 && z == 0) continue;
            level.setBlock(start.offset(x, 1, z), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(start.offset(x, 2, z), Blocks.STONE.defaultBlockState(), 3);
        }
        Villager actor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(2.5D, 1.0D, 2.5D));
        SurfaceAnchor target = anchor(helper, 6, 2);
        var goal = FrontierV3GoalNavigation.Goal.routed(order(target), List.of(), bounds(helper));
        helper.runAtTickTime(1, () -> FrontierV3GoalNavigation.pursue(level, actor, goal));
        helper.runAtTickTime(25, () -> helper.assertTrue(FrontierV3GoalNavigation.pursue(level, actor, goal).status()
                == FrontierV3GoalNavigation.Status.BLOCKED, "a real obstruction has a finite local failure"));
        helper.runAtTickTime(50, () -> {
            level.setBlock(start.east().above(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(start.east().above(2), Blocks.AIR.defaultBlockState(), 3);
            for (int turn = 0; turn < 120 && !FrontierV3SemanticMovement.arrived(level, actor, target); turn++) {
                var result = FrontierV3GoalNavigation.pursue(level, actor, goal);
                helper.assertTrue(result.status() == FrontierV3GoalNavigation.Status.IN_PROGRESS,
                        "a fresh physical candidate must resume the unchanged order: " + result);
                FrontierV3GoalNavigation.advanceAtEntityBoundary(actor); actor.aiStep();
            }
            helper.assertTrue(FrontierV3SemanticMovement.arrived(level, actor, target), "clearance must restore movement");
            FrontierV3GoalNavigation.stop(actor); actor.discard(); helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 110)
    public static void wideTransitPassesHintBeforeCenteringButStillProvesFinalArrival(GameTestHelper helper) {
        floor(helper); var level = helper.getLevel();
        // Wide native nodes use a width-dependent offset. Leave their full
        // footprint clear: the former east/south walls blocked every transit
        // candidate, correctly selecting the ordinary final-goal fallback.
        for (int x = 1; x <= 7; x++) for (int z = 1; z <= 7; z++) {
            level.setBlock(helper.absolutePos(new BlockPos(x, 1, z)), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(helper.absolutePos(new BlockPos(x, 2, z)), Blocks.AIR.defaultBlockState(), 3);
        }
        var animal = helper.spawnWithNoFreeWill(EntityType.DONKEY, new Vec3(2.5, 1, 2.5));
        var hint = new java.util.ArrayList<SurfaceAnchor>();
        for (int x = 2; x <= 6; x++) hint.add(anchor(helper, x, 2));
        for (int z = 3; z <= 6; z++) hint.add(anchor(helper, 6, z));
        for (int x = 5; x >= 2; x--) hint.add(anchor(helper, x, 6));
        for (int z = 5; z >= 3; z--) hint.add(anchor(helper, 2, z));
        hint.add(anchor(helper, 3, 3)); hint.add(anchor(helper, 4, 3));
        var target = hint.getLast();
        var goal = FrontierV3GoalNavigation.Goal.routed(order(target), hint, bounds(helper));
        helper.runAfterDelay(1, () -> {
            boolean passed = false;
            for (int turn = 0; turn < 240 && !FrontierV3SemanticMovement.arrived(level, animal, target); turn++) {
                var stations = FrontierV3MinecraftGoalNavigation.observation(animal).targets();
                var handoff = stations.isEmpty() ? java.util.Optional.<SurfaceAnchor>empty()
                        : FrontierV3MinecraftGoalNavigation.transitHandoff(animal,
                            new FrontierV3MinecraftGoalNavigation.Demand(stations, goal.scope(), goal.order()), goal.legalStations());
                if (handoff.isPresent()) {
                    helper.assertTrue(!goal.legalStations().contains(handoff.orElseThrow()), "transit must not waive final arrival");
                    passed |= !FrontierV3SemanticMovement.arrived(level, animal, handoff.orElseThrow());
                }
                var result = FrontierV3GoalNavigation.pursue(level, animal, goal);
                helper.assertTrue(result.status() != FrontierV3GoalNavigation.Status.ARRIVED,
                        "passing a hint cannot report the terminal task as complete");
                FrontierV3GoalNavigation.advanceAtEntityBoundary(animal); animal.aiStep();
            }
            helper.assertTrue(passed, "wide body must hand off before exact intermediate centering");
            helper.assertTrue(FrontierV3SemanticMovement.arrived(level, animal, target), "final work station still requires actual arrival: " + animal.position());
            FrontierV3GoalNavigation.stop(animal); animal.discard(); helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 180)
    public static void unreachableFirstExitBatchDoesNotCancelTheNinthReachableExit(GameTestHelper helper) {
        floor(helper); var level = helper.getLevel();
        // All eight northern supports stand safely but cannot be reached through this wall.
        for (int x = 1; x <= 6; x++) for (int y = 1; y <= 3; y++)
            level.setBlock(helper.absolutePos(new BlockPos(x, y, 3)), Blocks.STONE.defaultBlockState(), 3);
        var candidates = new java.util.ArrayList<SurfaceAnchor>();
        for (int x = 1; x <= 4; x++) for (int z = 1; z <= 2; z++) candidates.add(anchor(helper, x, z));
        var exit = anchor(helper, 5, 5); candidates.add(exit);
        var actor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(3.5D, 1.0D, 5.5D));
        var pass = new java.util.concurrent.atomic.AtomicReference<>(new FrontierV3GoalAlternatives(candidates));
        var later = new java.util.concurrent.atomic.AtomicBoolean();
        helper.onEachTick(() -> {
            var current = pass.get().nextPassIfExhausted(); pass.set(current);
            var batch = current.batch();
            var order = new MovementOrder(new SubjectId("test:exit-owner"), new SubjectId("test:exit-actor"), 0, 1,
                    batch, TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.ANY_DECLARED_STATION);
            var result = FrontierV3GoalNavigation.pursue(level, actor,
                    FrontierV3GoalNavigation.Goal.routed(order, List.of(), bounds(helper)));
            if (FrontierV3GoalAlternatives.reconsider(result)) pass.set(current.reject(batch));
            later.set(later.get() || batch.equals(List.of(exit)));
            FrontierV3GoalNavigation.advanceAtEntityBoundary(actor);
            if (FrontierV3SemanticMovement.arrived(level, actor, exit)) {
                helper.assertTrue(later.get(), "the later supported exit must actually be selected and walked");
                FrontierV3GoalNavigation.stop(actor); actor.discard(); helper.succeed();
            }
        });
    }

    private static void floor(GameTestHelper helper) {
        for (int x = 0; x <= 7; x++) for (int z = 0; z <= 7; z++) {
            BlockPos support = helper.absolutePos(new BlockPos(x, 0, z));
            helper.getLevel().setBlock(support, Blocks.STONE.defaultBlockState(), 3);
            helper.getLevel().setBlock(support.above(), Blocks.AIR.defaultBlockState(), 3);
            helper.getLevel().setBlock(support.above(2), Blocks.AIR.defaultBlockState(), 3);
            if (x == 0 || x == 7 || z == 0 || z == 7) {
                helper.getLevel().setBlock(support.above(), Blocks.STONE.defaultBlockState(), 3);
                helper.getLevel().setBlock(support.above(2), Blocks.STONE.defaultBlockState(), 3);
            }
        }
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 100)
    public static void repeatedRoutedGoalRefreshPreservesPathAndCompletesOneBlockAscent(GameTestHelper helper) {
        floor(helper);
        var level = helper.getLevel();
        for (int x = 3; x <= 6; x++) for (int z = 1; z <= 6; z++) {
            level.setBlock(helper.absolutePos(new BlockPos(x, 1, z)), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(helper.absolutePos(new BlockPos(x, 2, z)), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(helper.absolutePos(new BlockPos(x, 3, z)), Blocks.AIR.defaultBlockState(), 3);
        }
        Villager actor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(1.5D, 1.0D, 2.5D));
        List<SurfaceAnchor> hint = IntStream.rangeClosed(1, 6).mapToObj(x -> {
            BlockPos support = helper.absolutePos(new BlockPos(x, x >= 3 ? 1 : 0, 2));
            return SurfaceAnchor.at(support.getX(), support.getY(), support.getZ());
        }).toList();
        SurfaceAnchor target = hint.getLast();
        var goal = FrontierV3GoalNavigation.Goal.routed(order(target), hint, bounds(helper));
        helper.runAfterDelay(1, () -> {
            FrontierV3GoalNavigation.pursue(level, actor, goal);
            var originalPath = actor.getNavigation().getPath();
            helper.assertTrue(originalPath != null, "the real +1 path must exist");
            FrontierV3GoalNavigation.pursue(level, actor, goal);
            helper.assertTrue(actor.getNavigation().getPath() == originalPath,
                    "acquiring the native actuator must not delete the route leg and restart the same path");
            for (int turn = 0; turn < 180 && !FrontierV3SemanticMovement.arrived(level, actor, target); turn++) {
                var result = FrontierV3GoalNavigation.pursue(level, actor, goal);
                helper.assertTrue(result.status() == FrontierV3GoalNavigation.Status.IN_PROGRESS,
                        "same-goal refresh must not block the supported ascent: " + result);
                FrontierV3GoalNavigation.advanceAtEntityBoundary(actor);
                actor.aiStep();
            }
            helper.assertTrue(FrontierV3SemanticMovement.arrived(level, actor, target),
                    "repeated production pursuit must complete the jump and land: " + actor.position());
            FrontierV3GoalNavigation.stop(actor);
            actor.discard(); helper.succeed();
        });
    }
    private static SurfaceAnchor anchor(GameTestHelper helper, int x, int z) {
        BlockPos support = helper.absolutePos(new BlockPos(x, 0, z));
        return SurfaceAnchor.at(support.getX(), support.getY(), support.getZ());
    }
    private static WorldBounds bounds(GameTestHelper helper) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        return new WorldBounds(origin.getX(), origin.getZ(), 8, 8);
    }
    private static MovementOrder order(SurfaceAnchor target) {
        return new MovementOrder(new SubjectId("test:route-owner"), new SubjectId("test:route-actor"), 0, 1,
                List.of(target), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
    }
}
