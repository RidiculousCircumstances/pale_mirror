package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ResidentMealServiceAccess;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus;
import io.farfrontier.palemirror.frontier.v3.process.AmbientActorProcess;
import io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess;
import io.farfrontier.palemirror.frontier.v3.model.AmbientLeasePrepared;
import io.farfrontier.palemirror.frontier.v3.model.AmbientLeaseRestartAbsenceObserved;
import io.farfrontier.palemirror.frontier.v3.model.AmbientLeaseReleased;
import io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementHotObserved;
import io.farfrontier.palemirror.frontier.v3.model.ResidentMealHotAccessCleared;
import io.farfrontier.palemirror.frontier.v3.model.ServiceAccessCoordinator;
import io.farfrontier.palemirror.frontier.v3.model.AmbientLeaseStatus;
import io.farfrontier.palemirror.frontier.v3.model.AmbientLeaseTransition;
import io.farfrontier.palemirror.frontier.v3.model.AmbientActorLease;
import io.farfrontier.palemirror.frontier.v3.model.AmbientGoalKind;
import io.farfrontier.palemirror.frontier.v3.model.ResidentMeal;
import io.farfrontier.palemirror.frontier.v3.model.ResidentDiningPlaces;
import io.farfrontier.palemirror.frontier.v3.model.ResidentMealHotArrived;
import io.farfrontier.palemirror.frontier.v3.model.Bioform;
import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.FrontierSceneAdmission;
import io.farfrontier.palemirror.frontier.v3.model.FrontierSettlementAssaultBattlefield;
import io.farfrontier.palemirror.frontier.v3.model.FrontierSceneBehaviors;
import io.farfrontier.palemirror.frontier.v3.model.SceneLeaseStatus;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.model.ResidentMigrationJourney;
import io.farfrontier.palemirror.frontier.v3.model.ResidentMigrationStatus;
import io.farfrontier.palemirror.frontier.v3.model.ResidentTransitAdvanced;
import io.farfrontier.palemirror.frontier.v3.model.ScoutPatrolAdvanced;
import io.farfrontier.palemirror.frontier.v3.model.HumanTacticalFunctionProjection;
import io.farfrontier.palemirror.frontier.v3.model.HivePhysiologySupport;
import io.farfrontier.palemirror.frontier.v3.model.HiveMobilization;
import io.farfrontier.palemirror.frontier.v3.model.HiveMobilizationAssemblyAdvanced;
import io.farfrontier.palemirror.frontier.v3.model.HiveMobilizationConflicted;
import io.farfrontier.palemirror.frontier.v3.model.HiveMobilizationConflictReason;
import io.farfrontier.palemirror.frontier.v3.model.HiveMobilizationDiagnosticProducer;
import io.farfrontier.palemirror.frontier.v3.model.HiveMobilizationStatus;
import io.farfrontier.palemirror.frontier.v3.model.HiveTaskAssembly;
import io.farfrontier.palemirror.frontier.v3.model.EngineeringToolCustody;
import io.farfrontier.palemirror.frontier.v3.process.HiveScoutPatrolProcess;
import io.farfrontier.palemirror.frontier.v3.model.EngineeringWorkAssembly;
import io.farfrontier.palemirror.frontier.v3.model.EngineeringWorkOrder;
import io.farfrontier.palemirror.frontier.v3.model.RouteConstruction;
import io.farfrontier.palemirror.frontier.v3.model.RouteConstructionAssemblyAdvanced;
import io.farfrontier.palemirror.frontier.v3.model.RouteMaintenance;
import io.farfrontier.palemirror.frontier.v3.model.RouteMaintenanceAssemblyAdvanced;
import io.farfrontier.palemirror.frontier.v3.model.Settlement;
import io.farfrontier.palemirror.frontier.v3.model.SettlementAccessPort;
import io.farfrontier.palemirror.frontier.v3.model.SettlementStructure;
import io.farfrontier.palemirror.frontier.v3.model.StructureKind;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3AmbientActorExecutor.*;

/** Controlled ambient movement and typed directed-arrival observations. */
final class FrontierV3AmbientMovementExecutor {
    private FrontierV3AmbientMovementExecutor() { }

    static boolean pursueLocalGoal(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, FrontierWorldState state, SubjectId actorId, Mob body, AmbientActorLease lease) {
        if (FrontierV3PedestrianCourtesy.active(body)) return false;
        // Admission is the scout policy's typed command, not permission for unowned motion.
        if (lease.goal() == AmbientGoalKind.SCOUT_PATROL && HiveScoutPatrolProcess.active(state, actorId).isEmpty()) {
            var started = HiveScoutPatrolProcess.start(state, actorId);
            try { HiveScoutPatrolProcess.reduceStarted(state, state.bootstrap().hive().id(), started); }
            catch (IllegalArgumentException unavailable) { return false; }
            var result = submit(runtime, "scout-patrol-admission", actorId.value(), started);
            FrontierV3DiagnosticTrace.record(level.getServer(), "scout-patrol:" + actorId.value(), "scout_patrol_started", actorId, result);
            return result instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted;
        }
        var actuation = (lease.goal() == AmbientGoalKind.SCOUT_PATROL
                ? FrontierV3ScoutPatrolMotion.capture(state, runtime, body, lease)
                : FrontierV3AmbientActuation.capture(state, runtime, body, lease)).orElse(null);
        if (actuation == null) return false;
        if (FrontierV3LocalGoalCorrection.pursueActivity(level, body, actuation)) return false;
        if (lease.goal() == AmbientGoalKind.ACTOR_MOVEMENT) {
            FrontierV3ActorMovementNavigation.pursue(level, runtime, state, body, lease,
                    state.actorMovements().get(actorId));
            return false;
        }
        if (lease.goal() == AmbientGoalKind.MEAL) {
            ResidentMeal meal = state.humanPopulation().meals().get(actorId);
            if (meal != null && meal.phase() == ResidentMeal.Phase.MOVE
                    && FrontierV3AmbientServiceOccupancy.observe(level, runtime, state, actorId, body, lease)) return true;
            FrontierV3ResidentMealNavigation.pursue(level, runtime, state, body, lease,
                    meal);
            return false;
        }
        if (lease.goal() == AmbientGoalKind.TRANSIT) {
            ResidentMigrationJourney journey = state.humanPopulation().migration(actorId);
            if (journey == null || journey.status() != ResidentMigrationStatus.EN_ROUTE || journey.arriving()
                    || !lease.goalBody().equals(BodyPosition.above(new SurfaceAnchor(journey.nextColdPosition())))) {
                FrontierV3GoalNavigation.stop(body, actuation);
                return false;
            }
            Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.TraversalRejoin> approach;
            try { approach = io.farfrontier.palemirror.frontier.v3.model.ResidentMigrationJourneyKnowledge.approach(state, journey); }
            catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable pending) {
                FrontierV3GoalNavigation.stop(body, actuation);
                FrontierV3PhysicalWaitTrace.actor(body, state, actorId,
                        "transit-approach:" + pending.status() + ":" + pending.getMessage());
                return false;
            }
            if (journey.spatial().pending() && approach.isEmpty()) {
                FrontierV3GoalNavigation.stop(body, actuation);
                return false;
            }
            var hint = approach.map(value -> value.path().subList(value.cursor(), value.path().size()))
                    .orElseGet(() -> journey.route().subList(journey.routeIndex(), journey.nextRouteIndex() + 1)
                            .stream().map(io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor::new).toList());
            FrontierV3GoalNavigation.pursue(level, body, FrontierV3GoalNavigation.Goal.routed(
                    io.farfrontier.palemirror.frontier.v3.model.ResidentMigrationJourneyKnowledge.order(journey, journey.routeRevision()),
                    hint, state.bootstrap().bounds()), actuation);
            return false;
        }
        if (lease.goal() == AmbientGoalKind.SCOUT_PATROL && !lease.goalBody().equals(state.actorLocations().get(actorId).body())) {
            BlockPos physicalTarget = minecraftBody(lease.goalBody());
            if (!FrontierV3LoadedWorld.ready(level, physicalTarget) || !FrontierV3StandingPosition.hasExactStandingColumn(level, lease.goalBody().supportingSurface().support(),
                        state.actorLocations().get(actorId).navigationProfile())) {
                FrontierV3GoalNavigation.stop(body, actuation);
                return false;
            }
            var journey = HiveScoutPatrolProcess.journey(state, actorId);
            FrontierV3GoalNavigation.pursue(level, body,
                    FrontierV3GoalNavigation.Goal.routed(journey.order(), List.of(), state.bootstrap().bounds()), actuation);
            return false;
        }
        if (lease.goal() == AmbientGoalKind.HIVE_TASK_ASSEMBLY) {
            HiveTaskAssembly.Member member = hiveAssemblyMember(state, actorId, lease);
            HiveMobilization mobilization = assemblingMobilization(state, actorId);
            if (mobilization == null || member == null || member.arrived()) {
                FrontierV3GoalNavigation.stop(body, actuation);
                return false;
            }
            HiveTaskAssembly assembly = mobilization.assembly().orElseThrow();
            if (!assembly.safeAdvances().contains(actorId)) {
                FrontierV3GoalNavigation.stop(body, actuation);
                return false;
            }
            BlockPos physicalTarget = minecraftBody(lease.goalBody());
            if (!FrontierV3LoadedWorld.ready(level, physicalTarget)) {
                FrontierV3GoalNavigation.stop(body, actuation);
                return false;
            }
            if (!FrontierV3StandingPosition.hasExactStandingColumn(level, lease.goalBody().supportingSurface().support(),
                        state.actorLocations().get(actorId).navigationProfile())) {
                io.farfrontier.palemirror.frontier.v3.api.CommandResult result = submit(runtime, "ambient-hive-assembly-blocked",
                        actorId.value(), HiveMobilizationDiagnosticProducer.ASSEMBLY_PATH_BLOCKED.create(mobilization.id(),
                                new io.farfrontier.palemirror.frontier.v3.model.HiveAssemblyBlockage(actorId, member)));
                FrontierV3DiagnosticTrace.record(level.getServer(), "hive-assembly:" + mobilization.id().value(),
                        "hive_assembly_path_blocked", actorId, result);
                FrontierV3GoalNavigation.stop(body, actuation);
                return result instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted;
            }
            pursueDeclaredGoal(level, state, body, lease, actuation);
            return false;
        }
        if (lease.goal() == AmbientGoalKind.HIVE_TASK_RETURN) {
            return FrontierV3HiveReturnMotion.pursue(level, runtime, state, actorId, body, lease, actuation);
        }
        if (lease.goal() == AmbientGoalKind.ENGINEERING_ASSEMBLY) {
            EngineeringWorkAssembly.Member member = engineeringAssemblyMember(state, actorId, lease);
            if (member == null || !member.canAdvance()) {
                FrontierV3GoalNavigation.stop(body, actuation);
                return false;
            }
            EngineeringWorkAssembly assembly = engineeringProject(state, actorId).assembly().orElseThrow();
            if (!assembly.safeAdvances().contains(actorId)) {
                FrontierV3GoalNavigation.stop(body, actuation);
                return false;
            }
            BlockPos physicalTarget = minecraftBody(lease.goalBody());
            if (!FrontierV3LoadedWorld.ready(level, physicalTarget) || !FrontierV3StandingPosition.hasExactStandingColumn(level, lease.goalBody().supportingSurface().support(),
                        state.actorLocations().get(actorId).navigationProfile())) {
                FrontierV3GoalNavigation.stop(body, actuation);
                return false;
            }
            pursueDeclaredGoal(level, state, body, lease, actuation);
            return false;
        }
        if (FrontierV3AmbientActorLocalTargets.directedGoal(lease)) {
            pursueDeclaredGoal(level, state, body, lease, actuation);
        } else {
            // Idle presentation is not a second locomotion owner or permission to orbit.
            if (FrontierV3AmbientServiceOccupancy.observe(level, runtime, state, actorId, body, lease)) return true;
            if (FrontierV3ServicePointClearance.pursue(level, runtime, state, body, lease, actuation)) return false;
            FrontierV3GoalNavigation.stop(body, actuation);
        }
        return false;
    }

    private static void pursueDeclaredGoal(ServerLevel level, FrontierWorldState state, Mob body, AmbientActorLease lease,
                                           FrontierV3ActorActuation actuation) {
        FrontierV3GoalNavigation.pursue(level, body, FrontierV3GoalNavigation.Goal.station(lease.goalBody().supportingSurface(),
                new FrontierV3NavigationScope.ObservedWorld(state.bootstrap().bounds())), actuation);
    }
    static boolean observeDirectedArrival(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, FrontierWorldState state,
                                                   SubjectId actorId, Mob body, AmbientActorLease lease) {
        if (FrontierV3PedestrianCourtesy.active(body)) return false;
        var actuation = (lease.goal() == AmbientGoalKind.SCOUT_PATROL
                ? FrontierV3ScoutPatrolMotion.capture(state, runtime, body, lease)
                : FrontierV3AmbientActuation.capture(state, runtime, body, lease)).orElse(null);
        if (actuation == null) return false;
        if (FrontierV3BodyObservation.capture(body).support().isEmpty()) return false;
        if (lease.goal() == AmbientGoalKind.ACTOR_MOVEMENT) {
            var movement = state.actorMovements().get(actorId);
            if (movement == null) return false;
            BodyPosition observed = observedBody(body);
            boolean arrived = movement.order().arrivedAt(observed.supportingSurface())
                    && FrontierV3SemanticMovement.arrived(level, body, observed.supportingSurface());
            boolean exited = ServiceAccessCoordinator.witnessedActorMovementExit(state, movement, observed);
            if (!arrived && !exited) return false;
            var witness = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorHotObservation(
                    actuation.id(), lease.revision());
            if (arrived) FrontierV3GoalNavigation.stop(body, actuation);
            if (!FrontierV3ActorBodyController.inspectCurrent(level, runtime, body) || !actuation.current(body)) return false;
            // Intermediate service exit is a physical fact, not completion of this movement.
            if (!arrived) return false;
            var result = submit(runtime, "ambient-actor-movement-observed", actorId.value(),
                    new ActorMovementHotObserved(actorId, movement.order().goalRevision(), lease.revision(), observed, witness));
            FrontierV3DiagnosticTrace.record(level.getServer(), "actor-movement:" + actorId.value(),
                    "actor_movement_arrived", actorId, result);
            return result instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted;
        }
        if (lease.goal() == AmbientGoalKind.MEAL) {
            ResidentMeal meal = state.humanPopulation().meals().get(actorId);
            if (meal == null) return false;
            if (meal.phase() == ResidentMeal.Phase.MOVE
                    && FrontierV3SemanticMovement.arrived(level, body, lease.goalBody().supportingSurface())
                    || meal.phase() == ResidentMeal.Phase.MOVE_TO_DINING
                        && ResidentMealProcess.atDiningDestination(state, meal, observedBody(body))) {
                var witness = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorHotObservation(
                        actuation.id(), lease.revision());
                ResidentMealHotArrived arrival = new ResidentMealHotArrived(actorId, lease.revision(), observedBody(body), witness);
                // The HOT body may have reached the socket while another resident
                // took the turn. Keep its exact meal and body; retry observation
                // when that turn clears instead of quarantining the whole world.
                if (!FrontierV3ActorBodyController.inspectCurrent(level, runtime, body) || !actuation.current(body)) return false;
                if (!ResidentMealProcess.hotArrivalHasServiceTurn(runtime.decodedState().orElseThrow(), actorId, arrival)) return false;
                FrontierV3GoalNavigation.stop(body, actuation);
                var result = submit(runtime, "ambient-meal-arrived", actorId.value(), arrival);
                FrontierV3DiagnosticTrace.record(level.getServer(), "resident-meal:" + actorId.value(),
                        "resident_meal_hot_arrived", actorId, result);
                return result instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted;
            }
            if (ResidentMealServiceAccess.witnessedExit(state, meal, observedBody(body))
                    || meal.phase() == ResidentMeal.Phase.CLEAR_ACCESS
                        && ServiceAccessCoordinator.boundary(state, meal.depotId()).cleared(observedBody(body))) {
                var cleared = new ResidentMealHotAccessCleared(actorId, lease.revision(), observedBody(body),
                        new io.farfrontier.palemirror.frontier.v3.model.execution.ActorHotObservation(
                                actuation.id(), lease.revision()));
                if (!FrontierV3ActorBodyController.inspectCurrent(level, runtime, body) || !actuation.current(body)) return false;
                var result = submit(runtime, "ambient-meal-access-cleared", actorId.value(),
                        cleared);
                FrontierV3DiagnosticTrace.record(level.getServer(), "resident-meal:" + actorId.value(),
                        "resident_meal_hot_access_cleared", actorId, result);
                return result instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted;
            }
            return FrontierV3ResidentMealPhysicalEffect.tick(level, runtime, state, actorId, body, lease);
        }
        if (lease.goal() == AmbientGoalKind.ENGINEERING_ASSEMBLY) return observeEngineeringAssemblyArrival(level, runtime, state, actorId, body, lease, actuation);
        if (lease.goal() == AmbientGoalKind.HIVE_TASK_ASSEMBLY) return observeHiveAssemblyArrival(level, runtime, state, actorId, body, lease, actuation);
        if (lease.goal() == AmbientGoalKind.HIVE_TASK_RETURN) return FrontierV3HiveReturnMotion.observeArrival(level, runtime, state, actorId, body, lease, actuation);
        if (lease.goal() == AmbientGoalKind.SCOUT_PATROL) return observeScoutPatrolArrival(level, runtime, state, actorId, body, lease, actuation);
        if (lease.goal() == AmbientGoalKind.WORK) {
            return FrontierV3SemanticMovement.arrived(level, body, lease.goalBody().supportingSurface())
                    && drainAfterDemandHysteresis(level, runtime, actorId, body);
        }
        if (lease.goal() != AmbientGoalKind.TRANSIT) return false;
        ResidentMigrationJourney journey = state.humanPopulation().migration(actorId);
        if (journey == null || journey.status() != ResidentMigrationStatus.EN_ROUTE || journey.arriving()
                || !lease.goalBody().equals(BodyPosition.above(new SurfaceAnchor(journey.nextColdPosition())))) return false;
        if (!FrontierV3SemanticMovement.arrived(level, body, lease.goalBody().supportingSurface())) return false;
        // Body owner records actual arrival; this family receipt only advances the journey.
        if (!FrontierV3ActorBodyController.inspectCurrent(level, runtime, body)) return false;
        io.farfrontier.palemirror.frontier.v3.api.CommandResult result = submit(runtime, "ambient-transit", actorId.value(),
                new ResidentTransitAdvanced(actorId, journey.nextRouteIndex(), journey.routeRevision(), lease.revision(),
                        journey.executionId(), actuation.id().body()));
        FrontierV3DiagnosticTrace.record(level.getServer(), "resident-transit:" + actorId.value(), "resident_transit_advanced", actorId, result);
        return true;
    }
    private static boolean observeEngineeringAssemblyArrival(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                                              FrontierWorldState state, SubjectId actorId, Mob body, AmbientActorLease lease,
                                                              FrontierV3ActorActuation actuation) {
        EngineeringWorkAssembly.Member member = engineeringAssemblyMember(state, actorId, lease);
        EngineeringWorkOrder project = engineeringProject(state, actorId);
        if (project == null || member == null || !member.canAdvance()
                || !FrontierV3SemanticMovement.arrived(level, body, lease.goalBody().supportingSurface())) return false;
        EngineeringWorkAssembly assembly = project.assembly().orElseThrow();
        if (!assembly.safeAdvances().contains(actorId)) return false;
        if (!FrontierV3ActorBodyController.inspectCurrent(level, runtime, body)) return false;
        io.farfrontier.palemirror.frontier.v3.api.CommandResult result = submit(runtime, "ambient-engineering-assembly", actorId.value(),
                assemblyAdvanced(state, project, assembly.advance(actorId),
                        new io.farfrontier.palemirror.frontier.v3.model.EngineeringHotArrival(actuation.id(), lease.revision())));
        FrontierV3DiagnosticTrace.record(level.getServer(), "engineering:" + project.id().value(),
                "engineering_assembly_advanced", actorId, result);
        return true;
    }
    private static boolean observeHiveAssemblyArrival(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                                       FrontierWorldState state, SubjectId actorId, Mob body, AmbientActorLease lease,
                                                       FrontierV3ActorActuation actuation) {
        HiveMobilization mobilization = assemblingMobilization(state, actorId);
        HiveTaskAssembly.Member member = hiveAssemblyMember(state, actorId, lease);
        if (mobilization == null || member == null || member.arrived()
                || !FrontierV3SemanticMovement.arrived(level, body, lease.goalBody().supportingSurface())) return false;
        HiveTaskAssembly assembly = mobilization.assembly().orElseThrow();
        if (!assembly.safeAdvances().contains(actorId)) {
            FrontierV3GoalNavigation.stop(body, actuation);
            return false;
        }
        if (!FrontierV3ActorBodyController.inspectCurrent(level, runtime, body)) return false;
        io.farfrontier.palemirror.frontier.v3.api.CommandResult result = submit(runtime, "ambient-hive-assembly", actorId.value(),
                new HiveMobilizationAssemblyAdvanced(mobilization.id(), actorId,
                        io.farfrontier.palemirror.frontier.v3.model.HiveTraversalStep.hot(member, actuation.id().body(), lease.revision()),
                        actuation.id().execution()));
        FrontierV3DiagnosticTrace.record(level.getServer(), "hive-assembly:" + mobilization.id().value(),
                "hive_assembly_advanced", actorId, result);
        return true;
    }
    private static boolean observeScoutPatrolArrival(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, FrontierWorldState state,
                                                      SubjectId actorId, Mob body, AmbientActorLease lease, FrontierV3ActorActuation actuation) {
        if (!FrontierV3SemanticMovement.arrived(level, body, lease.goalBody().supportingSurface())) return false;
        var journey = HiveScoutPatrolProcess.journey(state, actorId);
        if (!lease.goalBody().equals(journey.target().standingBody())
                || !HiveScoutPatrolProcess.hasSurveyedSuccessor(state, actorId, journey.target())) return false;
        var receipt = new ScoutPatrolAdvanced(actuation.id().execution(), journey.goalRevision(),
                runtime.canonicalState().orElseThrow().instant().ticks(), journey.target(),
                state.actorLocations().get(actorId).supportingSurface(),
                Optional.of(new ScoutPatrolAdvanced.HotArrival(actuation.id(), lease.revision())));
        if (!FrontierV3ActorBodyController.inspectCurrent(level, runtime, body)) return false;
        io.farfrontier.palemirror.frontier.v3.api.CommandResult result = submit(runtime, "ambient-scout-patrol", actorId.value(),
                receipt);
        FrontierV3DiagnosticTrace.record(level.getServer(), "scout-patrol:" + actorId.value(), "scout_patrol_advanced", actorId, result);
        return true;
    }
    private static EngineeringWorkOrder engineeringProject(FrontierWorldState state, SubjectId actorId) {
        return io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionAuthority.owner(state, actorId)
                .filter(project -> project.assembly().isPresent()).orElse(null);
    }
    static EngineeringWorkAssembly.Member engineeringAssemblyMember(FrontierWorldState state, SubjectId actorId, AmbientActorLease lease) {
        EngineeringWorkOrder project = engineeringProject(state, actorId);
        if (project == null || lease.goal() != AmbientGoalKind.ENGINEERING_ASSEMBLY) return null;
        EngineeringWorkAssembly.Member member = project.assembly().orElseThrow().members().get(actorId);
        SurfaceAnchor expected = member.ambientTarget();
        return lease.goalBody().equals(expected.standingBody()) ? member : null;
    }
    private static HiveMobilization assemblingMobilization(FrontierWorldState state, SubjectId actorId) {
        return io.farfrontier.palemirror.frontier.v3.model.HiveAssemblyExecutionAuthority.owner(state, actorId)
                .filter(mobilization -> mobilization.status() == HiveMobilizationStatus.ASSEMBLING)
                .orElse(null);
    }
    static HiveTaskAssembly.Member hiveAssemblyMember(FrontierWorldState state, SubjectId actorId, AmbientActorLease lease) {
        HiveMobilization mobilization = assemblingMobilization(state, actorId);
        if (mobilization == null || lease.goal() != AmbientGoalKind.HIVE_TASK_ASSEMBLY) return null;
        HiveTaskAssembly.Member member = mobilization.assembly().orElseThrow().members().get(actorId);
        SurfaceAnchor expected = member.arrived() ? member.currentSurface() : member.nextSurface();
        return lease.goalBody().equals(expected.standingBody()) ? member : null;
    }
    private static FrontierPayload assemblyAdvanced(FrontierWorldState state, EngineeringWorkOrder project, EngineeringWorkAssembly assembly,
                                                    io.farfrontier.palemirror.frontier.v3.model.EngineeringHotArrival arrival) {
        return switch (project) {
            case RouteConstruction construction -> io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.constructionAssemblyAdvanced(state, construction.id(), assembly, Optional.of(arrival));
            case RouteMaintenance maintenance -> io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceAssemblyAdvanced(state, maintenance.id(), assembly, Optional.of(arrival));
        };
    }
}
