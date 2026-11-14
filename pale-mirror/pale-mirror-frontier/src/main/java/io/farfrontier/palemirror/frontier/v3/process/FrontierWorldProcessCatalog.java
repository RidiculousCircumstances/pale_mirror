package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.kernel.DeterministicProcessDescriptor;
import io.farfrontier.palemirror.frontier.v3.kernel.DeterministicProcessRegistry;
import io.farfrontier.palemirror.frontier.v3.kernel.CommandPlan;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.api.FrontierEvent;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.List;
import java.util.Map;
import java.util.Set;
import static io.farfrontier.palemirror.frontier.v3.process.ProcessTypeSets.types;
import static io.farfrontier.palemirror.frontier.v3.process.ProcessTypeSets.union;
import static io.farfrontier.palemirror.frontier.v3.process.ScheduledReviewAdmission.coalescedReview;
import static io.farfrontier.palemirror.frontier.v3.process.ScheduledReviewAdmission.policyReview;
import static io.farfrontier.palemirror.frontier.v3.process.ScheduledReviewAdmission.detached;
import static io.farfrontier.palemirror.frontier.v3.process.ScheduledPlanningRecovery.withPlanningRecovery;

/**
 * Closed ownership catalog for the installed Frontier world processes.
 *
 * <p>This is intentionally an explicit finite composition rather than classpath discovery.
 * Descriptor ownership, executable owner and scheduler routing are all checked at startup, so
 * a newly declared durable payload cannot become a dead catalog entry.</p>
 */
public final class FrontierWorldProcessCatalog {
    private static final Set<String> KERNEL = types(
            "kernel.reconsideration_requested",
            "kernel.schedule_created", "kernel.schedule_cancelled", "kernel.schedule_consumed", "kernel.schedule_rescheduled",
            "frontier.kernel_quarantine_observed");
    private static final Set<String> PHYSICAL = types(IndependentContainerSlotChanged.TYPE,
            "frontier.container_player_edit_observed", "frontier.resource_storage_adopted", "frontier.resource_storage_declared", "frontier.resource_storage_policy_changed",
            "frontier.ground_resource_destroyed", "frontier.ground_resource_player_withdrawal",
            "frontier.structure_cell_observed", "frontier.physical_delta_observed", "frontier.physical_deltas_observed", "frontier.physical_intent_prepared", "frontier.physical_intent_transition",
            "frontier.structure_damaged", "frontier.resource_deposited", "frontier.fungible_stack_layout_observed",
            "frontier.fungible_resource_handoff_observed", "frontier.fungible_stock_departure_observed",
            "frontier.fungible_stock_contribution_observed", "frontier.fungible_stack_bindings_released",
            "frontier.exact_item_custody_changed",
            "frontier.exact_item_destroyed", "frontier.inventory_conflict_observed", "frontier.container_surface_transition");
    private static final Set<String> REPLICA_CUSTODY = types(
            "frontier.physical_replica_declared", "frontier.physical_replica_emitted", "frontier.physical_replica_observed", "frontier.physical_replica_conflict_observed",
            "frontier.reference_mutation_closed", "frontier.reference_mutation_observed", "frontier.physical_custody_acquired",
            "frontier.projection_custody_prepared", "frontier.projection_custody_confirmed",
            "frontier.reference_projection_prepared", "frontier.reference_projection_deferred",
            "frontier.reference_surface_verified",
            "frontier.projection_conflict_observed",
            "frontier.physical_custody_checkpointed", "frontier.physical_custody_unresolved", "frontier.physical_custody_released",
            "frontier.fenced_recovery_prepared", "frontier.fenced_recovery_running", "frontier.fenced_recovery_observed", "frontier.fenced_recovery_confirmed",
            "frontier.fenced_recovery_revoked_to_cold", "frontier.fenced_recovery_ambiguous", "frontier.fenced_recovery_abandoned");
    private static final Set<String> AMBIENT = types(
            "frontier.ambient_body_confirmed",
            "frontier.ambient_lease_prepared",
            "frontier.ambient_lease_released", "frontier.ambient_lease_transition", "frontier.ambient_lease_restart_absence_observed");
    private static final Set<String> SCENES = types(
            "frontier.scene_lease_transition", "frontier.scene_lease_released_v2",
            "frontier.scene_lease_recovery_unresolved", "frontier.scene_lease_recovery_revoked", "frontier.settlement_assault_scene_lease_prepared",
            "frontier.settlement_assault_scene_lease_handoff", "frontier.engineering_work_scene_lease_prepared",
            "frontier.engineering_work_scene_lease_handoff");
    private static final Set<String> POPULATION = types(
            "frontier.resident_born", "frontier.resident_migrated", "frontier.resident_migration_started",
            "frontier.resident_migration_advanced", "frontier.resident_migration_rejoin_advanced", "frontier.resident_transit_advanced", "frontier.resident_migration_blocked",
            "frontier.resident_migration_resumed", "frontier.resident_birth_started", "frontier.resident_birth_cancelled",
            "frontier.settlement_provision_started", "frontier.settlement_provision_started_v2",
            "frontier.settlement_provision_consumed", "frontier.settlement_provision_resolved",
            "frontier.resident_starvation_integrated", "frontier.resident_need_integrated", "frontier.resident_metabolism_changed", "frontier.resident_work_modifiers_changed",
            "frontier.resident_meal_started",
            "frontier.resident_meal_cold_step", "frontier.resident_meal_grounded", "frontier.resident_meal_hot_arrived",
            "frontier.resident_meal_hot_effect_prepared", "frontier.resident_meal_hot_effect_cancelled", "frontier.resident_meal_hot_effect_observed",
            "frontier.resident_meal_resource_effect_observed",
            "frontier.resident_meal_portion_disposition_observed",
            "frontier.resident_meal_hot_hand_materialized", "frontier.resident_meal_hot_hand_released",
            "frontier.resident_meal_hot_access_cleared", "frontier.resident_meal_clearance_required", "frontier.resident_meal_dining_required", "frontier.resident_meal_entrance_requested",
            "frontier.resident_meal_seat_reselected", "frontier.resident_meal_cold_seat_reselected", "frontier.resident_meal_approach_required",
            "frontier.resident_health_transition", "frontier.settlement_quarantine_transition",
            "frontier.medical_treatment_started", "frontier.medical_treatment_transition",
            "frontier.medical_treatment_scene_lease_prepared", "frontier.medical_treatment_scene_lease_handoff");
    private static final Set<String> ACTOR_MOVEMENT = types("frontier.actor_movement_grounded",
            "frontier.actor_movement_cold_advanced", "frontier.actor_movement_cold_route_started",
            "frontier.actor_movement_hot_observed", "frontier.actor_movement_interrupted", "frontier.actor_movement_started");
    private static final Set<String> ACTOR_EXECUTION = types("frontier.actor_execution_resumed", "frontier.actor_presence_started");
    private static final Set<String> ACTOR_BODY = types("frontier.actor_body_released", "frontier.actor_body_unloaded", "frontier.actor_body_present", "frontier.actor_body_inspected", "frontier.actor_body_died");
    private static final Set<String> ECONOMY = types(
            "frontier.company_registered", "frontier.employment_contract_opened", "frontier.employment_contract_terminated",
            "frontier.market_demand_opened", "frontier.market_quote_published", "frontier.market_work_order_accepted",
            "frontier.market_work_order_cancelled", "frontier.market_relationship_incident_recorded", "frontier.market_demand_expired", "frontier.market_demand_cancelled",
            "frontier.production_started", "frontier.production_completed", "frontier.fungible_production_completed",
            "frontier.production_work_progressed", "frontier.production_work_traversal_advanced",
            "frontier.production_cold_work_advanced", "frontier.bakery_cold_step", "frontier.bakery_input_reallocated", "frontier.bakery_storage_retargeted",
            "frontier.bakery_hot_effect_prepared", "frontier.bakery_hot_effect_observed", "frontier.bakery_retired_effect_observed", "frontier.bakery_death_settled", "frontier.bakery_hot_delivery_aborted", "frontier.bakery_work_changed",
            "frontier.bakery_hot_hand_release", "frontier.bakery_hot_hand_materialized", "frontier.bakery_hot_block_changed", "frontier.bakery_scene_reconciled",
            "frontier.bakery_station_scene_reconciled", "frontier.production_work_traversal_blocked",
            "frontier.production_work_scene_lease_prepared", "frontier.production_work_scene_lease_handoff", "frontier.production_work_scene_preparation_aborted", "frontier.production_work_scene_finalized",
            "frontier.production_blocked", "frontier.production_interrupted");
    private static final Set<String> RESOURCE_SITES = types(
            "frontier.resource_site_growth_advanced", "frontier.resource_site_preparation_started",
            "frontier.resource_site_prepared", "frontier.resource_site_harvest_started",
            "frontier.resource_site_harvest_crop_prepared", "frontier.field_equipment_changed",
            "frontier.harvest_death_settled", "frontier.harvest_retired_effect_observed", "frontier.harvest_retired_delivery_observed",
            "frontier.harvest_retired_hand_observed", "frontier.resource_site_harvest_progressed",
            "frontier.resource_site_harvest_cold_work_completed", "frontier.resource_site_harvest_work_acknowledged",
            "frontier.resource_site_harvest_scene_reconciled",
            "frontier.resource_site_harvest_effect_reconciled",
            "frontier.resource_site_harvest_hand_projected",
            "frontier.resource_site_harvest_hand_release", "frontier.resource_site_harvest_work_suspended",
            "frontier.resource_site_harvest_cold_traversal_advanced", "frontier.resource_site_harvest_cold_goal_advanced", "frontier.resource_site_harvest_cold_goal_held", "frontier.resource_site_harvest_returned",
            "frontier.resource_site_harvest_segment_renewed", "frontier.resource_site_harvest_blocked_cell_skipped", "frontier.resource_site_harvest_immature_cell_skipped", "frontier.resource_site_harvest_work_changed",
            "frontier.resource_site_harvest_target_retargeted", "frontier.resource_site_harvest_route_blocked",
            "frontier.resource_site_harvest_storage_retargeted",
            "frontier.resource_site_harvest_hot_traversal_advanced", "frontier.resource_site_harvest_hot_goal_arrived",
            "frontier.resource_site_harvest_batch_prepared", "frontier.resource_site_harvest_batch_delivered",
            "frontier.resource_site_harvest_scene_lease_prepared",
            "frontier.resource_site_harvest_scene_preparation_aborted",
            "frontier.resource_site_harvest_scene_lease_handoff",
            "frontier.resource_site_conflict_observed", "frontier.resource_field_cell_observed", "frontier.resource_field_work_access_observed",
            "frontier.resource_field_world_change_held", "frontier.resource_field_world_change_acknowledged",
            "frontier.resource_field_foreign_change_held", "frontier.resource_field_foreign_cell_observed",
            "frontier.resource_field_foreign_change_acknowledged",
            "frontier.resource_field_player_break_prepared");
    private static final Set<String> HIVE = types(
            "frontier.infection_changed", "frontier.hive_growth_started", "frontier.hive_growth_biomass_consumed",
            "frontier.hive_growth_completed", "frontier.hive_growth_blocked", "frontier.hive_nutrient_transfer_started",
            "frontier.hive_nutrient_transfer_advanced", "frontier.hive_nutrient_transfer_completed",
            "frontier.hive_nutrient_transfer_blocked", "frontier.hive_nutrient_transfer_endpoint_prepared",
            "frontier.hive_territory_observed", "frontier.hive_settlement_observed",
            "frontier.hive_doctrine_selected", "frontier.scout_patrol_advanced", "frontier.scout_patrol_started",
            "frontier.settlement_assault_started", "frontier.settlement_assault_attacker_advanced", "frontier.settlement_assault_formation_observed", "frontier.settlement_assault_march_issue_observed",
            "frontier.settlement_assault_transition", "frontier.settlement_assault_strike", "frontier.settlement_assault_resolved", "frontier.deferred_aftermath_prepared", "frontier.deferred_aftermath_resolved",
            "frontier.hive_mobilization_started", "frontier.hive_mobilization_release_started",
            "frontier.hive_mobilization_cocoon_released", "frontier.hive_mobilization_assembly_advanced", "frontier.hive_mobilization_return_advanced", "frontier.hive_mobilization_departed", "frontier.hive_mobilization_conflicted");
    private static final Set<String> INFRASTRUCTURE = types(
            "frontier.route_construction_started", "frontier.route_construction_material_loaded",
            "frontier.route_construction_assembly_started", "frontier.route_construction_assembly_advanced",
            "frontier.route_construction_assembly_approach_planned",
            "frontier.route_maintenance_started", "frontier.route_maintenance_material_loaded",
            "frontier.route_maintenance_assembly_started", "frontier.route_maintenance_assembly_advanced",
            "frontier.route_maintenance_assembly_approach_planned",
            "frontier.route_maintenance_closed",
            "frontier.route_topology_cutover", "frontier.route_patrol_started", "frontier.route_patrol_spatial_planned", "frontier.route_patrol_formation_advanced", "frontier.route_patrol_formation_observed",
            "frontier.route_patrol_obstruction_confirmed", "frontier.route_patrol_failed", "frontier.route_patrol_blocked",
            "frontier.route_patrol_scene_lease_prepared", "frontier.route_patrol_scene_lease_handoff");
    private static final Set<String> SETTLEMENT_SERVICE_WORK = types(
            "frontier.settlement_service_work_started", "frontier.settlement_service_work_scene_lease_prepared",
            "frontier.settlement_service_work_scene_lease_handoff", "frontier.settlement_service_work_traversal_advanced",
            "frontier.settlement_service_work_traversal_blocked", "frontier.settlement_service_work_progressed");
    private static final Set<String> STRATEGY = types(
            "frontier.settlement_infection_observed", "frontier.settlement_work_policy_changed", "frontier.strategic_objective_selected",
            "frontier.strategic_task_planned", "frontier.strategic_task_transition");
    private static final Set<String> ALL_WORLD = union(physicalCommands(), REPLICA_CUSTODY, AMBIENT, SCENES, POPULATION, ACTOR_MOVEMENT, ACTOR_EXECUTION, ACTOR_BODY, ECONOMY, RESOURCE_SITES,
            HIVE, INFRASTRUCTURE, SETTLEMENT_SERVICE_WORK, STRATEGY, GoodsTradeProcessModule.TYPES, ShipmentProcessModule.TYPES,
            UnitGroupProcessModule.TYPES, TransportMissionProcessModule.TYPES, UnitInventoryProcessModule.TYPES, ExpeditionSupplyProcessModule.TYPES, ExtractionWorkProcessModule.TYPES,
DefenderEquipmentReturnVisitProcessModule.TYPES, ProductionStationProcessModule.TYPES, CultivationProcessModule.TYPES, ForestryProcessModule.TYPES, GuardProcessModule.TYPES, SecurityProcessModule.TYPES,
                CombatProcessModule.TYPES, RangedProcessModule.TYPES, GuardAmmunitionProcessModule.TYPES,ClinicalProcessModule.TYPES,RestPlaceProcessModule.TYPES,SeatProcessModule.TYPES,
                        ResidentRoutineProcessModule.TYPES, EvasionProcessModule.TYPES);
    private static final Map<String, FrontierWorldProcessModule> MODULES = Map.ofEntries(
            Map.entry("forestry", new ForestryProcessModule()),
            Map.entry("guard", new GuardProcessModule()),
            Map.entry("clinical-care",new ClinicalProcessModule()),Map.entry("rest-place",new RestPlaceProcessModule()),Map.entry("seat-contact",new SeatProcessModule()),Map.entry("resident-routines",new ResidentRoutineProcessModule()),
            Map.entry("security", new SecurityProcessModule()),
            Map.entry("combat", new CombatProcessModule()),
            Map.entry("ranged-combat", new RangedProcessModule()),
            Map.entry("guard-ammunition", new GuardAmmunitionProcessModule()),
            Map.entry("evasion",new EvasionProcessModule()),
            Map.entry("cultivation", new CultivationProcessModule()),
            Map.entry("defender-equipment-return-visit", new DefenderEquipmentReturnVisitProcessModule()),
            Map.entry("extraction", new ExtractionWorkProcessModule()),
            Map.entry("physical-observation", new FrontierPhysicalProcessModule()),
            Map.entry("replica-custody", new FrontierReplicaCustodyProcessModule()),
            Map.entry("ambient-actors", new FrontierAmbientProcessModule()),
            Map.entry("scene-lifecycle", new FrontierSceneLifecycleProcessModule()),
            Map.entry("population", new FrontierPopulationProcessModule()),
            Map.entry("actor-movement", new FrontierActorMovementProcessModule()),
            Map.entry("actor-execution", new FrontierActorExecutionProcessModule()),
            Map.entry("actor-body", new FrontierActorBodyProcessModule(io.farfrontier.palemirror.frontier.v3.model.FrontierActorDeathConsequences.INSTANCE,
                    FrontierActorDeathFollowUps::plan, ResidentLifeScheduleRetirement::afterDeath)),
            Map.entry("economy", new FrontierEconomyProcessModule()),
            Map.entry("production-stations", new ProductionStationProcessModule()),
            Map.entry("goods-trade", new GoodsTradeProcessModule()),
            Map.entry("shipments", new ShipmentProcessModule()),
            Map.entry("unit-groups", new UnitGroupProcessModule()),
            Map.entry("pedestrian-planning", new PedestrianPlanningProcessModule()),
            Map.entry("navigation-geometry", new NavigationGeometryProcessModule()),
            Map.entry("transport-missions", new TransportMissionProcessModule()),
            Map.entry("unit-inventory", new UnitInventoryProcessModule()),
            Map.entry("expedition-supplies", new ExpeditionSupplyProcessModule()),
            Map.entry("resource-sites", new FrontierResourceSiteProcessModule()),
            Map.entry("hive", new FrontierHiveProcessModule()),
            Map.entry("infrastructure", new FrontierInfrastructureProcessModule()),
            Map.entry("settlement-service-work", new FrontierSettlementServiceWorkProcessModule()),
            Map.entry("strategy", new FrontierStrategyProcessModule()));
    private static final List<FrontierWorldProcessModule> ORDERED_MODULES = MODULES.entrySet().stream()
            .sorted(Map.Entry.comparingByKey()).map(Map.Entry::getValue).toList();
    private static final PhysicalIntentLifecycleCapabilities PHYSICAL_LIFECYCLES =
            PhysicalIntentLifecycleCapabilities.compose(MODULES.values());
    @FunctionalInterface
    private interface ExecutionTimePlanner {
        List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action,
                                io.farfrontier.palemirror.frontier.v3.api.SimInstant executionInstant);
    }
    /** An execution-time owner cannot silently inherit the deadline-only default. */
    private static FrontierScheduledPlanner atExecutionTime(ExecutionTimePlanner planner) {
        return new FrontierScheduledPlanner() {
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                throw new IllegalArgumentException("scheduled planning requires its execution instant");
            }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action,
                                                      io.farfrontier.palemirror.frontier.v3.api.SimInstant currentInstant) {
                return planner.plan(state, action, currentInstant);
            }
        };
    }
    private static final Map<String, FrontierScheduledPlanner> SCHEDULED_PLANNERS = Map.ofEntries(
            Map.entry(ResidentRoutineProcess.PROGRESS, ScheduledReviewAdmission.coalescedContinuation(ResidentRoutineProcess.planner())),
            Map.entry(EvasionProcess.REVIEW,coalescedReview(withPlanningRecovery(EvasionReviewAdvice.planner()))),
            Map.entry(io.farfrontier.palemirror.frontier.v3.model.security.SecurityReview.KIND, coalescedReview(SecurityReviewAdvice.planner())),
            Map.entry(io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalContinuation.REVIEW,coalescedReview(withPlanningRecovery(atExecutionTime((state,action,instant)->ClinicalCareProcess.review(state,action,instant.ticks()))))),
            Map.entry(io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalContinuation.PROGRESS,ScheduledReviewAdmission.coalescedContinuation(withPlanningRecovery(atExecutionTime((state,action,
                instant)->ClinicalCareProcess.progress(state,action,instant.ticks()))))),
            Map.entry(GuardContinuation.REVIEW, coalescedReview(withPlanningRecovery(GuardReviewAdvice.planner()))),
            Map.entry(GuardContinuation.PROGRESS, ScheduledReviewAdmission.coalescedContinuation(withPlanningRecovery(
                    GuardProgressAdvice.planner()))),
            Map.entry(CultivationProcessModule.REVIEW, coalescedReview(CultivationProcessModule.planner())),
            Map.entry(ProductionStationProcessModule.REVIEW, ProductionStationProcessModule.planner()),
            Map.entry(ResourceHaulingPolicy.REVIEW, coalescedReview(withPlanningRecovery(atExecutionTime(ResourceHaulingPolicy::plan)))),
            Map.entry(ForestryContinuation.REVIEW, coalescedReview(withPlanningRecovery(
                    ForestryWorkProcess.reviewPlanner()))),
            Map.entry(ForestryContinuation.PROGRESS, detached(withPlanningRecovery(ForestryWorkProcess.progressPlanner()))),
            Map.entry(ExtractionContinuation.REVIEW, coalescedReview(withPlanningRecovery(NativeExtractionReviewAdvice.planner()))),
            Map.entry(ExtractionContinuation.PROGRESS, detached(withPlanningRecovery(new FrontierScheduledPlanner() {
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                    return ExtractionWorkProcess.progress(state, action, action.dueAt().ticks());
                }
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, io.farfrontier.palemirror.frontier.v3.api.SimInstant instant) {
                    return ExtractionWorkProcess.progress(state, action, instant.ticks());
                }
                @Override public boolean held(FrontierWorldState state, ScheduledAction action) { return ExtractionWorkProcess.held(state, action); }
            }))),
            Map.entry(HivePresenceProcess.INITIALIZE, HivePresenceProcess.planner()),
            Map.entry("frontier.hive.infection.task", HiveInfectionProcess.planner()),
            Map.entry("frontier.settlement.production.task.start", detached(withPlanningRecovery(atExecutionTime(
                    (state, action, instant) -> ProductionProcess.planStart(state, action, instant.ticks()))))),
            Map.entry("frontier.settlement.production.task.complete", withPlanningRecovery(new FrontierScheduledPlanner() {
                // One progress review per exact job; effects and movement retain their own receipts.
                @Override public boolean acceptsReconsideration() { return true; }
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                    return ProductionProcess.planCompletion(state, action);
                }
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action,
                                                         io.farfrontier.palemirror.frontier.v3.api.SimInstant currentInstant) {
                    return ProductionProcess.planCompletion(state, action, currentInstant.ticks());
                }
                @Override public boolean held(FrontierWorldState state, ScheduledAction action) {
                    return ProductionProcess.completionHeld(state, action);
                }
                @Override public Set<SubjectId> wakeDependencies(FrontierWorldState state, ScheduledAction action) {
                    return ProductionProcess.completionWakeDependencies(state, action);
                }
            })),
            Map.entry("frontier.hive.growth.task.start", HiveGrowthProcess.startPlanner()),
            Map.entry("frontier.hive.growth.task.complete", HiveGrowthProcess.completionPlanner()),
            Map.entry("frontier.hive.nutrient.transfer.progress", HiveNutrientTransferProcess.planner()),
            Map.entry("frontier.hive.mobilization.assembly_progress", (state, action) -> HiveMobilizationProcess.planAssemblyProgress(state, action)),
            Map.entry("frontier.hive.mobilization.return_progress", HiveReturnProgressAdvice.planner()),
            Map.entry("frontier.population.birth.review", PopulationBirthReviewAdvice.planner()),
            Map.entry("frontier.population.birth.complete", PopulationBirthProcess.completionPlanner()),
            Map.entry("frontier.population.migration.review", (state, action) -> PopulationMigrationProcess.planReview(state, action)),
            Map.entry("frontier.population.migration.progress", withPlanningRecovery(PopulationMigrationProgressAdvice.planner())),
            Map.entry(DefenderEquipmentProcess.REVIEW_ACTION, (state, action) -> DefenderEquipmentProcess.plan(state, action)),
            Map.entry(DefenderEquipmentReturnProcess.REVIEW_ACTION, (state, action) -> DefenderEquipmentReturnProcess.plan(state, action)),
            Map.entry(ResidentNeedProcess.REVIEW, ResidentNeedProcess.planner()),
            Map.entry(ResidentActivityProcess.REVIEW, detached(withPlanningRecovery(new FrontierScheduledPlanner() {
                @Override public boolean admissionInPreparation(ScheduledAction action) { return true; }
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                    return ResidentActivityProcess.plan(state, action);
                }
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action,
                                                          io.farfrontier.palemirror.frontier.v3.api.SimInstant currentInstant) {
                    return ResidentActivityProcess.plan(state, action, currentInstant.ticks());
                }
                @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory<FrontierWorldState>> advice(
                        FrontierWorldState state, ScheduledAction action, io.farfrontier.palemirror.frontier.v3.api.SimInstant at) {
                    return ResidentActivityOwnerAdvice.capture(state, action, at);
                }
                @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation> preparation(
                        FrontierWorldState state, ScheduledAction action, io.farfrontier.palemirror.frontier.v3.api.SimInstant at) {
                    if (state.humanPopulation().resident(action.subject()) != null) return java.util.Optional.empty();
                    return java.util.Optional.of(new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation.Ready(
                            () -> ResidentActivityProcess.plan(state, action, at.ticks())));
                }
                @Override public boolean held(FrontierWorldState state, ScheduledAction action) {
                    return ResidentActivityProcess.held(state, action);
                }
                @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold<FrontierWorldState>>
                        holdProof(FrontierWorldState state, ScheduledAction action) {
                    return ResidentActivityProcess.holdProof(state, action);
                }
                @Override public Set<SubjectId> wakeDependencies(FrontierWorldState state, ScheduledAction action) {
                    return ResidentActivityProcess.wakeDependencies(state, action.subject());
                }
            }))),
            Map.entry(ResidentMealProcess.PROGRESS, withPlanningRecovery(new FrontierScheduledPlanner() {
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                    return ResidentMealProcess.planProgress(state, action);
                }
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action,
                                                          io.farfrontier.palemirror.frontier.v3.api.SimInstant currentInstant) {
                    return ResidentMealProcess.planProgress(state, action, currentInstant.ticks());
                }
                @Override public boolean held(FrontierWorldState state, ScheduledAction action) {
                    return ResidentMealProcess.held(state, action);
                }
                @Override public Set<SubjectId> wakeDependencies(FrontierWorldState state, ScheduledAction action) {
                    return ResidentMealProcess.wakeDependencies(state, action);
                }
            })),
            Map.entry(GoodsTradeReceiptProcess.REVIEW, atExecutionTime(GoodsTradeReceiptProcess::plan)),
            Map.entry(InternalShipmentReceipts.RECEIVE, InternalShipmentReceipts.planner()),
            Map.entry(GoodsParticipantProcess.REVIEW, coalescedReview(withPlanningRecovery(GoodsParticipantProcess.planner()))),
            Map.entry(GoodsParticipantWakeup.OPPORTUNITY, ScheduledReviewAdmission.coalescedContinuation(withPlanningRecovery(GoodsParticipantProcess.planner()))),
            Map.entry(ShipmentProcess.PROGRESS, withPlanningRecovery(new FrontierScheduledPlanner() {
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                    return ShipmentProcess.plan(state, action, action.dueAt().ticks());
                }
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action,
                        io.farfrontier.palemirror.frontier.v3.api.SimInstant currentInstant) {
                    return ShipmentProcess.plan(state, action, currentInstant.ticks());
                }
                @Override public boolean held(FrontierWorldState state, ScheduledAction action) { return ShipmentProcess.held(state, action); }
                @Override public Set<SubjectId> wakeDependencies(FrontierWorldState state, ScheduledAction action) { return ShipmentProcess.wakeDependencies(state, action); }
            })),
            Map.entry(UnitGroupProcess.PROGRESS, withPlanningRecovery(atExecutionTime((state, action, instant) -> UnitGroupProcess.plan(state, action, instant.ticks())))),
            Map.entry(TransportMissionProcess.PROGRESS, withPlanningRecovery(new FrontierScheduledPlanner() {
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                    return TransportMissionProcess.plan(state, action, action.dueAt().ticks());
                }
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action,
                        io.farfrontier.palemirror.frontier.v3.api.SimInstant currentInstant) {
                    return TransportMissionProcess.plan(state, action, currentInstant.ticks());
                }
                @Override public boolean held(FrontierWorldState state, ScheduledAction action) {
                    return TransportMissionProcess.held(state, action);
                }
                @Override public Set<SubjectId> wakeDependencies(FrontierWorldState state, ScheduledAction action) {
                    return TransportMissionProcess.wakeDependencies(state, action);
                }
            })),
            Map.entry(ActorMovementProcess.PROGRESS, detached(withPlanningRecovery(new FrontierScheduledPlanner() {
                @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory<FrontierWorldState>> advice(
                        FrontierWorldState state, ScheduledAction action, io.farfrontier.palemirror.frontier.v3.api.SimInstant at) {
                    var movement = state.actorMovements().get(action.subject());
                    var actor = state.actorLocations().get(action.subject());
                    if (movement == null || actor == null || actor.condition().status() != ActorLifeStatus.ALIVE
                            || ActorMovementProcess.held(state, action)) return java.util.Optional.empty();
                    return ActorMovementProviders.require(movement).advice(state, movement, action, at);
                }
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                    return ActorMovementProcess.plan(state, action, action.dueAt().ticks());
                }
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action,
                                                          io.farfrontier.palemirror.frontier.v3.api.SimInstant currentInstant) {
                    return ActorMovementProcess.plan(state, action, currentInstant.ticks());
                }
                @Override public boolean held(FrontierWorldState state, ScheduledAction action) {
                    return ActorMovementProcess.held(state, action);
                }
            }))),
            Map.entry("frontier.market.clear", withPlanningRecovery(atExecutionTime(
                    (state, action, instant) -> MarketClearingProcess.plan(state, action, instant.ticks())))),
            Map.entry("frontier.resource_site.growth", ResourceFieldGrowthProcess.planner()),
            Map.entry("frontier.resource_site.prepare", ResourceSiteProcess.preparationPlanner()),
            Map.entry("frontier.resource_site.harvest", detached(withPlanningRecovery(atExecutionTime(
                    (state, action, instant) -> ResourceSiteHarvestProcess.plan(state, action, instant.ticks()))))),
            Map.entry("frontier.resource_site.harvest.cold_progress", detached(withPlanningRecovery(new FrontierScheduledPlanner() {
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                    return ResourceSiteHarvestProcess.planColdProgress(state, action);
                }
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, io.farfrontier.palemirror.frontier.v3.api.SimInstant currentInstant) {
                    return ResourceSiteHarvestProcess.planColdProgress(state, action, currentInstant.ticks());
                }
                @Override public boolean held(FrontierWorldState state, ScheduledAction action) {
                    return ResourceSiteHarvestProcess.coldProgressHeld(state, action);
                }
                @Override public Set<SubjectId> wakeDependencies(FrontierWorldState state, ScheduledAction action) {
                    return ResourceSiteHarvestProcess.coldProgressWakeKeys(state, action);
                }
                @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory<FrontierWorldState>> advice(
                        FrontierWorldState state, ScheduledAction action, io.farfrontier.palemirror.frontier.v3.api.SimInstant at) {
                    return HarvestEquipmentReturnAdvice.capture(state, action, at);
                }
            }))),
            Map.entry("frontier.objective.resource_harvest", atExecutionTime((state, action, instant) ->
                    StrategicObjectiveProcess.planResourceHarvestOpportunity(state, action, instant.ticks()))),
            Map.entry("frontier.structural_repair.scan", (state, action) -> StructuralRepairProcess.plan(state, action)),
            Map.entry("frontier.route_construction.scan", withPlanningRecovery((state, action) -> RouteConstructionProcess.plan(state, action))),
            Map.entry("frontier.route_construction.start", (state, action) -> RouteConstructionProcess.planStart(state, action)),
            Map.entry("frontier.route_construction.assembly_progress", withPlanningRecovery((state, action) -> RouteConstructionProcess.planAssemblyProgress(state, action))),
            Map.entry("frontier.route_construction.progress", withPlanningRecovery((state, action) -> RouteConstructionProcess.planProgress(state, action))),
            Map.entry("frontier.route_construction.return_progress", withPlanningRecovery((state, action) -> RouteConstructionProcess.planReturnProgress(state, action))),
            Map.entry("frontier.route_maintenance.scan", withPlanningRecovery((state, action) -> RouteMaintenanceProcess.plan(state, action))),
            Map.entry("frontier.route_maintenance.assembly_progress", withPlanningRecovery((state, action) -> RouteMaintenanceProcess.planAssemblyProgress(state, action))),
            Map.entry("frontier.route_maintenance.progress", withPlanningRecovery((state, action) -> RouteMaintenanceProcess.planProgress(state, action))),
            Map.entry("frontier.route_maintenance.return_progress", withPlanningRecovery((state, action) -> RouteMaintenanceProcess.planReturnProgress(state, action))),
            Map.entry("frontier.route_patrol.start", RoutePatrolStartAdvice.planner()),
            Map.entry("frontier.route_patrol.progress", RoutePatrolProgressAdvice.planner()),
            Map.entry("frontier.hive.scout.patrol", HiveScoutPatrolProcess.planner()),
            Map.entry("frontier.decontamination.scan", withPlanningRecovery((state, action) -> SettlementServiceWorkProcess.planDecontamination(state, action))),
            Map.entry("frontier.objective.review", policyReview(withPlanningRecovery(new FrontierScheduledPlanner() {
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                    return StrategicObjectiveProcess.plan(state, action);
                }
                @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action,
                                                         io.farfrontier.palemirror.frontier.v3.api.SimInstant currentInstant) {
                    return StrategicObjectiveProcess.plan(state, action, currentInstant.ticks());
                }
            }))),
            Map.entry("frontier.objective.stock_reconsider", coalescedReview(withPlanningRecovery(atExecutionTime((state, action, instant) ->
                    StrategicObjectiveProcess.planStockReconsideration(state, action, instant.ticks()))))),
            Map.entry("frontier.objective.reconsider", withPlanningRecovery(atExecutionTime((state, action, instant) ->
                    StrategicObjectiveProcess.planReconsideration(state, action, instant.ticks())))),
            Map.entry("frontier.objective.assault", (state, action) -> StrategicObjectiveProcess.planAssaultOpportunity(state, action)),
            Map.entry("frontier.settlement_assault.start", (state, action) -> HiveSettlementAssaultProcess.planStart(state, action)),
            Map.entry("frontier.settlement_assault.progress", (state, action) -> HiveSettlementAssaultProcess.planProgress(state, action)),
            Map.entry("frontier.settlement_assault.combat", (state, action) -> HiveSettlementAssaultProcess.planCombat(state, action)));

    static {
        Set<String> declared = descriptors().stream().map(DeterministicProcessDescriptor::id)
                .filter(id -> !id.equals("kernel-schedule")).collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (!declared.equals(MODULES.keySet())) {
            throw new IllegalStateException("Frontier executable modules differ from declared process ownership; declared="
                    + declared + " modules=" + MODULES.keySet());
        }
    }

    private FrontierWorldProcessCatalog() { }

    public static List<DeterministicProcessDescriptor> descriptors() {
        return List.of(
                descriptor("kernel-schedule", Set.of(), Set.of(), KERNEL, emissions("kernel-schedule"), KERNEL),
                descriptor("physical-observation", physicalCommands(), Set.of(), PHYSICAL, emissions("physical-observation"), physicalCommands()),
                descriptor("replica-custody", replicaCustodyCommands(), Set.of(), REPLICA_CUSTODY, emissions("replica-custody"), REPLICA_CUSTODY),
                descriptor("ambient-actors", ambientCommands(), Set.of(), AMBIENT, emissions("ambient-actors"), AMBIENT),
                descriptor("scene-lifecycle", sceneCommands(), sceneSchedules(), SCENES, emissions("scene-lifecycle"), SCENES),
                descriptor("population", populationCommands(), populationSchedules(), POPULATION, emissions("population"), POPULATION),
                descriptor("actor-movement", types("frontier.actor_movement_hot_observed", "frontier.actor_movement_cold_requested"), types(ActorMovementProcess.PROGRESS),
                        ACTOR_MOVEMENT, emissions("actor-movement"), union(ACTOR_MOVEMENT, types("frontier.actor_movement_cold_requested"))),
                descriptor("actor-execution", types("frontier.actor_presence_started"), Set.of(), ACTOR_EXECUTION,
                        types("frontier.actor_presence_started"), ACTOR_EXECUTION),
                descriptor("actor-body", ACTOR_BODY, Set.of(), ACTOR_BODY, union(ACTOR_BODY,
                        types("frontier.production_blocked", "frontier.physical_intent_transition",
                    "frontier.strategic_task_transition", "frontier.market_work_order_cancelled", "kernel.schedule_cancelled")), ACTOR_BODY),
                descriptor("economy", economyCommands(), economySchedules(), ECONOMY, emissions("economy"), ECONOMY),
                descriptor("resource-sites", FrontierResourceSiteProcessModule.commands(), resourceSchedules(), RESOURCE_SITES, emissions("resource-sites"), RESOURCE_SITES),
                descriptor("hive", hiveCommands(), hiveSchedules(), HIVE, emissions("hive"), HIVE),
                descriptor("infrastructure", infrastructureCommands(), infrastructureSchedules(), INFRASTRUCTURE, emissions("infrastructure"), INFRASTRUCTURE),
                descriptor("settlement-service-work", serviceWorkCommands(), serviceWorkSchedules(), SETTLEMENT_SERVICE_WORK,
                        emissions("settlement-service-work"), SETTLEMENT_SERVICE_WORK),
                descriptor("strategy", strategyCommands(), strategySchedules(), STRATEGY, emissions("strategy"), STRATEGY),
                ProductionStationProcessModule.DESCRIPTOR, GoodsTradeProcessModule.DESCRIPTOR, ShipmentProcessModule.DESCRIPTOR, UnitGroupProcessModule.DESCRIPTOR, ExtractionWorkProcessModule.DESCRIPTOR,
                DefenderEquipmentReturnVisitProcessModule.DESCRIPTOR,
                TransportMissionProcessModule.DESCRIPTOR, UnitInventoryProcessModule.DESCRIPTOR, ExpeditionSupplyProcessModule.DESCRIPTOR,
                PedestrianPlanningProcessModule.DESCRIPTOR, NavigationGeometryProcessModule.DESCRIPTOR,
                    CultivationProcessModule.DESCRIPTOR, ForestryProcessModule.DESCRIPTOR, GuardProcessModule.DESCRIPTOR,
                    SecurityProcessModule.DESCRIPTOR, CombatProcessModule.DESCRIPTOR,RangedProcessModule.DESCRIPTOR,GuardAmmunitionProcessModule.DESCRIPTOR,ClinicalProcessModule.DESCRIPTOR,
                            RestPlaceProcessModule.DESCRIPTOR,SeatProcessModule.DESCRIPTOR,ResidentRoutineProcessModule.DESCRIPTOR,
                        EvasionProcessModule.DESCRIPTOR);
    }

    public static Set<String> allWorldPayloadTypes() { return ALL_WORLD; }

    /** Exposed only for deterministic composition tests; this is not a plugin registry. */
    public static Set<String> executableModuleIds() { return MODULES.keySet(); }

    public static Set<String> scheduledKinds() { return SCHEDULED_PLANNERS.keySet(); }

    /** Startup/recovery fence for the exact owner/kind/role-schema capability composition. */
    public static void requirePhysicalLifecycleComposition() {
        // Touching the closed composition is intentional: static construction has already
        // rejected absence, duplicates and declaration drift.  Keeping this explicit lets
        // hydration establish the same fence before any recovered record can be dispatched.
        PHYSICAL_LIFECYCLES.fingerprint();
    }

    /** Recovery validates each durable intent against the currently installed closed declaration. */
    public static void requirePhysicalLifecycleState(FrontierWorldState state) {
        PHYSICAL_LIFECYCLES.requireRetainedState(state);
    }

    /** Read-only composition/pressure account; it never influences admission or mutation. */
    public static PhysicalIntentLifecycleCompositionDiagnostic physicalLifecycleDiagnostic(FrontierWorldState state) {
        return PHYSICAL_LIFECYCLES.diagnostic(state);
    }

    public static String physicalLifecycleFingerprint() { return PHYSICAL_LIFECYCLES.fingerprint(); }

    /** Routes only through the module selected by the registry's exact command-type owner. */
    public static CommandPlan planCommand(String processId, FrontierWorldState state, FrontierCommand command) {
        return module(processId).planCommand(state, command);
    }

    /** Routes only through the module selected by the registry's exact event-type owner. */
    public static FrontierWorldState reduce(String processId, FrontierWorldState state, FrontierEvent event) {
        FrontierSceneLeaseAdmissionGuard.require(state.actorLocations(), event.payload());
        return module(processId).reduce(state, event);
    }

    /** Exact registered reducer owner supplies same-transaction schedule retirement. */
    public static List<ScheduledAction> retiredSchedules(DeterministicProcessRegistry registry,
            FrontierWorldState previous, FrontierWorldState next, FrontierEvent event,
            java.util.function.Supplier<List<ScheduledAction>> pending) {
        String owner = registry.requireReducedEventOwner(event.payload().type());
        // Kernel receipts have no domain-process module and retire no domain schedule.
        // Validate their exact registered type instead of falling through to an unknown module.
        if (owner.equals("kernel-schedule")) {
            if (!KERNEL.contains(event.payload().type())) throw new IllegalArgumentException("undeclared kernel event");
            return List.of();
        }
        return module(owner)
                .retiredSchedules(previous, next, event, pending);
    }

    /** Only registered owners contribute reviews of the accepted transition. */
    public static List<ScheduledAction> reconsideredSchedules(DeterministicProcessRegistry registry,
            FrontierWorldState previous, FrontierWorldState next, io.farfrontier.palemirror.frontier.v3.api.SimInstant instant) {
        var actions = new java.util.ArrayList<ScheduledAction>();
        for (var module : ORDERED_MODULES) {
            for (var action : module.reconsideredSchedules(previous, next, instant)) {
                registry.requireScheduledOwner(action.kind());
                requireReconsideration(action);
                actions.add(action);
            }
        }
        return List.copyOf(actions);
    }

    /** Bootstrap is data-only; this catalog owns the finite initial process schedule. */
    public static List<ScheduledAction> initialSchedule(FrontierBootstrap bootstrap) {
        FrontierRuleset.Cadence cadence = bootstrap.ruleset().cadence();
        List<ScheduledAction> actions = new java.util.ArrayList<>(List.of(StructuralRepairProcess.scan(1, cadence.structuralRepairInitialScanTick()),
                RouteConstructionProcess.scan(1, cadence.routeConstructionInitialScanTick()), RouteMaintenanceProcess.scan(1, cadence.routeConstructionInitialScanTick()),
                SettlementServiceWorkProcess.scan(1, cadence.decontaminationInitialScanTick())));
        MODULES.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> actions.addAll(entry.getValue().initialSchedules(bootstrap)));
        for (int index = 0; index < bootstrap.settlements().size(); index++) {
            actions.add(StrategicObjectiveProcess.review(bootstrap.settlements().get(index).id(), 1,
                    cadence.settlementStrategicInitialReviewTick() + index * cadence.settlementInitialStagger()));
            if (!bootstrap.independentResidentLife()) actions.add(PopulationBirthProcess.review(bootstrap.settlements().get(index).id(), 1,
                    cadence.populationBirthInitialReviewTick() + index * cadence.settlementInitialStagger()));
        }
        for (Settlement settlement : bootstrap.settlements()) {
            actions.add(GoodsParticipantProcess.review(settlement.id(), bootstrap.ruleset().goodsTrade().supplyPlanning().enabled() ? 1 : bootstrap.ruleset().goodsTrade().reviewInterval()));
            for (Resident resident : bootstrap.legacyResidents(settlement)) {
                int metabolism = ResidentCharacteristics.initial(bootstrap.ruleset().residentLife(),
                        resident.id()).effectiveMetabolismPermille(0L);
                actions.add(ResidentNeedProcess.review(resident.id(), ResidentNutrition.nourishedAtTick(0L)
                        .nextThresholdTick(bootstrap.ruleset().residentLife(), metabolism)));
                actions.add(ResidentActivityProcess.review(resident.id(), 1L));
            }
        }
        if (!bootstrap.independentResidentLife()) actions.add(PopulationMigrationProcess.review(1, cadence.populationMigrationInitialReviewTick()));
        FrontierResourceSitePlan.compile(bootstrap).keySet().stream().sorted()
                .forEach(site -> actions.add(ResourceSiteProcess.preparation(site, cadence.resourceInitialPreparationTick())));
        // Scout cadence must depend only on scout order. Unrelated resident timers must not
        // delay first contact or turn the hive's initial patrol into a population-size effect.
        List<Bioform> scouts = bootstrap.hive().bioforms().stream().filter(Bioform::isScout)
                .filter(scout -> HivePhysiologySupport.initiallyDeployed(bootstrap.hive(), scout))
                .sorted(java.util.Comparator.comparing(Bioform::id)).toList();
        for (int index = 0; index < scouts.size(); index++)
            actions.add(HiveScoutPatrolProcess.patrol(scouts.get(index).id(), 1,
                    cadence.hiveScoutInitialPatrolTick() + index * cadence.hiveScoutInitialStagger()));
        actions.add(HivePresenceProcess.initialize(bootstrap.hive().id()));
        actions.add(StrategicObjectiveProcess.review(bootstrap.hive().id(), 1, cadence.hiveStrategicInitialReviewTick()));
        return List.copyOf(actions);
    }

    public static List<ProposedEvent> planScheduled(DeterministicProcessRegistry registry, FrontierWorldState state,
                                                     ScheduledAction action) {
        return planScheduled(registry, state, action, action.dueAt());
    }

    public static List<ProposedEvent> planScheduled(DeterministicProcessRegistry registry, FrontierWorldState state,
                                                     ScheduledAction action,
                                                     io.farfrontier.palemirror.frontier.v3.api.SimInstant currentInstant) {
        String processId = registry.requireScheduledOwner(action.kind());
        FrontierScheduledPlanner planner = SCHEDULED_PLANNERS.get(action.kind());
        if (planner == null) throw new IllegalStateException("registered scheduled kind has no planner: " + action.kind());
        return PedestrianPlanningContinuations.plan(action, () -> {
            List<ProposedEvent> planned = planner.plan(state, action, currentInstant);
            List<ProposedEvent> result = planned.isEmpty()
                    ? List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Cancelled(action.id()))) : planned;
            return registry.validateEmissions(processId, result);
        });
    }

    public static java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation> prepareScheduled(
            DeterministicProcessRegistry registry, FrontierWorldState state, ScheduledAction action,
            io.farfrontier.palemirror.frontier.v3.api.SimInstant instant) {
        return ScheduledPlanningPreparation.prepare(registry, SCHEDULED_PLANNERS.get(action.kind()), state, action, instant);
    }
    public static java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory<FrontierWorldState>> adviceScheduled(
            DeterministicProcessRegistry registry, FrontierWorldState state, ScheduledAction action,
            io.farfrontier.palemirror.frontier.v3.api.SimInstant instant) {
        return ScheduledPlanningPreparation.advice(registry, SCHEDULED_PLANNERS.get(action.kind()), state, action, instant);
    }

    public static boolean admissionInPreparation(DeterministicProcessRegistry registry, ScheduledAction action) {
        registry.requireScheduledOwner(action.kind());
        return java.util.Objects.requireNonNull(SCHEDULED_PLANNERS.get(action.kind()), "scheduled admission owner")
                .admissionInPreparation(action);
    }

    public static java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold<FrontierWorldState>> technicalHold(
            DeterministicProcessRegistry registry, FrontierWorldState state, ScheduledAction action, io.farfrontier.palemirror.frontier.v3.api.SimInstant at) {
        registry.requireScheduledOwner(action.kind());
        var planner = java.util.Objects.requireNonNull(SCHEDULED_PLANNERS.get(action.kind()), "scheduled technical-wait owner");
        return PedestrianPlanningContinuations.technicalHold(state, action, at).or(() -> planner.technicalHold(state, action, at));
    }

    /** Rebuild volatile dependencies once on runtime admission, without committing or replaying domain effects. */
    public static java.util.function.Supplier<PedestrianPlanningContinuations.Recovery> preparePlanningWaits(
            DeterministicProcessRegistry registry, FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.api.FrontierScheduleView view) {
        return ScheduledPlanningRecovery.prepareWaits(registry, state, view, SCHEDULED_PLANNERS);
    }
    public static void restorePlanningWaits(DeterministicProcessRegistry registry, FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.api.FrontierScheduleView view) {
        var retained = java.util.Set.copyOf(view.schedules());
        preparePlanningWaits(registry, state, view).get().publish(retained::contains);
    }

    public static boolean scheduledHeld(DeterministicProcessRegistry registry, FrontierWorldState state, ScheduledAction action) {
        registry.requireScheduledOwner(action.kind());
        FrontierScheduledPlanner planner = SCHEDULED_PLANNERS.get(action.kind());
        if (planner == null) throw new IllegalStateException("registered scheduled kind has no planner: " + action.kind());
        return PedestrianPlanningContinuations.held(action, () -> planner.held(state, action));
    }

    public static int scheduledAdmissionWeight(DeterministicProcessRegistry registry, FrontierWorldState state, ScheduledAction action) {
        registry.requireScheduledOwner(action.kind());
        FrontierScheduledPlanner planner = SCHEDULED_PLANNERS.get(action.kind());
        if (planner == null) throw new IllegalStateException("registered scheduled kind has no cost owner: " + action.kind());
        return planner.admissionWeight(state, action);
    }

    public static java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold<FrontierWorldState>>
            holdProof(DeterministicProcessRegistry registry, FrontierWorldState state, ScheduledAction action) {
        registry.requireScheduledOwner(action.kind());
        var planner = SCHEDULED_PLANNERS.get(action.kind());
        if (planner == null) throw new IllegalStateException("scheduled kind has no admission owner");
        return planner.holdProof(state, action);
    }
    public static void requireReconsideration(ScheduledAction action) {
        FrontierScheduledPlanner planner = SCHEDULED_PLANNERS.get(action.kind());
        if (planner == null || !planner.acceptsReconsideration())
            throw new IllegalArgumentException("scheduled owner has not declared coalescible review capability: " + action.kind());
    }

    /** Park only waits whose source/service owner has an exact wake address. */
    public static Set<io.farfrontier.palemirror.frontier.v3.api.SubjectId> holdWakeKeys(
            FrontierWorldState state, ScheduledAction action) {
        FrontierScheduledPlanner planner = SCHEDULED_PLANNERS.get(action.kind());
        if (planner == null) throw new IllegalStateException("scheduled kind has no wake owner: " + action.kind());
        if (PedestrianPlanningContinuations.waiting(action)) {
            PedestrianPlanningContinuations.markParked(action);
            return Set.of(action.subject());
        }
        return planner.wakeDependencies(state, action);
    }

    /** Derived invalidation; canonical facts and due order stay in the WAL-backed queue. */
    public static Set<io.farfrontier.palemirror.frontier.v3.api.SubjectId> wakeKeys(
            FrontierWorldState previous, FrontierWorldState next, FrontierEvent event) {
        java.util.HashSet<io.farfrontier.palemirror.frontier.v3.api.SubjectId> keys = new java.util.HashSet<>();
        var resident = next.humanPopulation().resident(event.subject());
        if (resident == null) resident = previous.humanPopulation().resident(event.subject());
        if (resident != null) keys.add(resident.id());
        keys.addAll(ProductionStationProcessModule.wakeKeys(previous, next));
        keys.addAll(RangedProcessModule.wakeKeys(previous, next));
        keys.addAll(ClinicalWorkAvailability.wakeKeys(previous, next));
        keys.addAll(ResidentMealOpportunity.planningWakeKeys(previous, next));

        // Geometry affects clearance independently of stock/access. This bounded settlement
        // dependency also covers observed player edits whose event subject is the executor.
        if (previous.physicalDeltas() != next.physicalDeltas()
                || previous.structureDamage() != next.structureDamage()
                || previous.routeTopology() != next.routeTopology()
                || previous.hiveColony().addedOrgans() != next.hiveColony().addedOrgans())
            next.bootstrap().settlements().forEach(settlement -> keys.add(settlement.id()));

        boolean accessChanged = previous.actorLocations() != next.actorLocations()
                || previous.ambientLeases() != next.ambientLeases()
                || previous.humanPopulation().meals() != next.humanPopulation().meals()
                || previous.actorMovements() != next.actorMovements()
                || previous.productionJobs() != next.productionJobs()
                || previous.resourceSites() != next.resourceSites()
                || previous.shipments() != next.shipments()
                || previous.extractionSites() != next.extractionSites()
                || previous.routeConstructions() != next.routeConstructions()
                || previous.routeMaintenances() != next.routeMaintenances()
                || previous.physicalIntents() != next.physicalIntents()
                || previous.actorExecutions() != next.actorExecutions();
        boolean stockChanged = previous.inventory().fungibleResources() != next.inventory().fungibleResources();
        boolean surfaceChanged = previous.inventory().surfaces() != next.inventory().surfaces();
        boolean policyChanged = previous.inventory().containers() != next.inventory().containers();
        boolean custodyChanged = previous.replicaCustody() != next.replicaCustody();
        boolean sceneChanged = previous.sceneLeases() != next.sceneLeases();
        if (accessChanged || stockChanged || custodyChanged || sceneChanged || surfaceChanged || policyChanged) keys.add(event.subject());
        if (previous.actorExecutions() != next.actorExecutions()) {
            ImmutableMapChanges.forEach(previous.actorExecutions().actors(), next.actorExecutions().actors(),
                    change -> keys.add(change.key()));
        }
        if (policyChanged) keys.addAll(StoragePolicyWakeKeys.changed(previous.inventory(), next.inventory()));
        if (accessChanged || sceneChanged || custodyChanged || stockChanged) {
            keys.addAll(ServiceAccessCoordinator.wakePoints(previous, next));
        }
        if (surfaceChanged) ImmutableMapChanges.forEach(previous.inventory().surfaces(), next.inventory().surfaces(),
                change -> keys.add(change.key()));
        if (!accessChanged && !stockChanged && !custodyChanged && !sceneChanged && !surfaceChanged && !policyChanged)
            return Set.copyOf(keys);
        if (sceneChanged) keys.addAll(SceneLeaseWakeKeys.changed(previous, next));
        keys.addAll(SettlementWakeAliases.changed(previous, next, event.subject(), resident, accessChanged, stockChanged, custodyChanged));
        return Set.copyOf(keys);
    }

    private static DeterministicProcessDescriptor descriptor(String id, Set<String> commands, Set<String> schedules,
                                                              Set<String> events, Set<String> emissions, Set<String> codecs) {
        return new DeterministicProcessDescriptor(id, commands, schedules, events, emissions, codecs);
    }

    private static Set<String> physicalCommands() { return union(PHYSICAL, types("frontier.physical_inventory_transfers_observed", PhysicalIntentStorageConfirmed.TYPE)); }
    private static Set<String> replicaCustodyCommands() { return REPLICA_CUSTODY; }
    private static Set<String> ambientCommands() { return types(
            "frontier.ambient_body_confirmed", "frontier.ambient_lease_prepared",
            "frontier.ambient_lease_released", "frontier.ambient_lease_transition", "frontier.ambient_lease_restart_absence_observed"); }
    private static Set<String> sceneCommands() { return types(
                    "frontier.scene_lease_transition",
            "frontier.scene_lease_released_v2", "frontier.scene_lease_recovery_unresolved", "frontier.scene_lease_recovery_revoked",
            "frontier.settlement_assault_scene_lease_prepared", "frontier.settlement_assault_scene_lease_handoff",
            "frontier.engineering_work_scene_lease_prepared", "frontier.engineering_work_scene_lease_handoff"); }
    private static Set<String> populationCommands() { return types(
            "frontier.resident_born", "frontier.resident_migrated", "frontier.resident_transit_advanced",
            "frontier.resident_metabolism_changed", "frontier.resident_work_modifiers_changed", "frontier.resident_meal_hot_arrived",
            "frontier.resident_meal_hot_effect_prepared", "frontier.resident_meal_hot_effect_cancelled", "frontier.resident_meal_hot_effect_observed",
            "frontier.resident_meal_resource_effect_observed",
            "frontier.resident_meal_portion_disposition_observed",
            "frontier.resident_meal_hot_hand_materialized", "frontier.resident_meal_hot_hand_released",
            "frontier.resident_meal_hot_access_cleared", "frontier.resident_meal_clearance_required", "frontier.resident_meal_dining_required", "frontier.resident_meal_entrance_requested", "frontier.resident_meal_seat_reselected",
            "frontier.medical_treatment_scene_lease_prepared", "frontier.medical_treatment_scene_lease_handoff"); }
    private static Set<String> economyCommands() { return types(
            "frontier.production_work_progressed", "frontier.production_work_traversal_advanced", "frontier.production_cold_work_advanced",
            "frontier.bakery_cold_step", "frontier.bakery_input_reallocated", "frontier.bakery_hot_effect_prepared",
            "frontier.bakery_hot_effect_observed", "frontier.bakery_retired_effect_observed", "frontier.bakery_death_settled", "frontier.bakery_hot_delivery_aborted", "frontier.bakery_work_changed", "frontier.bakery_hot_hand_release",
            "frontier.bakery_hot_hand_materialized", "frontier.bakery_hot_block_changed", "frontier.bakery_scene_reconciled",
            "frontier.bakery_station_scene_reconciled", "frontier.production_work_traversal_blocked",
            "frontier.production_work_scene_lease_prepared", "frontier.production_work_scene_lease_handoff"); }
    private static Set<String> hiveCommands() { return types("frontier.scout_patrol_advanced", "frontier.scout_patrol_started",
            "frontier.hive_mobilization_release_started", "frontier.hive_mobilization_cocoon_released", "frontier.hive_mobilization_assembly_advanced", "frontier.hive_mobilization_return_advanced",
            "frontier.hive_mobilization_conflicted", "frontier.deferred_aftermath_resolved",
            "frontier.settlement_assault_formation_observed", "frontier.settlement_assault_march_issue_observed"); }
    /**
     * These are the two physical-observation payloads that advance an already declared
     * engineering journey.  The infrastructure process verifies the exact HOT lease and
     * retained one-cell corridor transition before reducing either one.
     */
    private static Set<String> infrastructureCommands() { return types(
            "frontier.route_construction_assembly_advanced", "frontier.route_maintenance_assembly_advanced",
            "frontier.route_patrol_scene_lease_prepared", "frontier.route_patrol_scene_lease_handoff", "frontier.route_patrol_formation_observed",
            "frontier.route_patrol_spatial_planned", "frontier.route_patrol_blocked", "frontier.route_patrol_obstruction_confirmed"); }
    private static Set<String> serviceWorkCommands() { return types(
            "frontier.settlement_service_work_scene_lease_prepared", "frontier.settlement_service_work_scene_lease_handoff",
            "frontier.settlement_service_work_traversal_advanced", "frontier.settlement_service_work_traversal_blocked",
            "frontier.settlement_service_work_progressed"); }
    private static Set<String> strategyCommands() { return Set.of(); }

    private static Set<String> sceneSchedules() { return Set.of(); }
    private static Set<String> populationSchedules() { return types(
            "frontier.population.birth.review", "frontier.population.birth.complete", "frontier.population.migration.review",
            "frontier.population.migration.progress", DefenderEquipmentProcess.REVIEW_ACTION, DefenderEquipmentReturnProcess.REVIEW_ACTION,
            ResidentNeedProcess.REVIEW, ResidentActivityProcess.REVIEW, ResidentMealProcess.PROGRESS); }
    private static Set<String> economySchedules() { return types(
            "frontier.settlement.production.task.start", "frontier.settlement.production.task.complete",
            "frontier.market.clear"); }
    private static Set<String> resourceSchedules() { return types(
            "frontier.resource_site.growth", "frontier.resource_site.prepare", "frontier.resource_site.harvest",
            "frontier.resource_site.harvest.cold_progress", "frontier.objective.resource_harvest"); }
    private static Set<String> hiveSchedules() { return types(
            HivePresenceProcess.INITIALIZE,
            "frontier.hive.infection.task", "frontier.hive.growth.task.start", "frontier.hive.growth.task.complete",
            "frontier.hive.nutrient.transfer.progress", "frontier.hive.mobilization.assembly_progress", "frontier.hive.mobilization.return_progress", "frontier.hive.scout.patrol",
            "frontier.settlement_assault.start", "frontier.settlement_assault.progress", "frontier.settlement_assault.combat"); }
    private static Set<String> infrastructureSchedules() { return types(
            "frontier.structural_repair.scan", "frontier.route_construction.scan", "frontier.route_construction.start",
            "frontier.route_construction.assembly_progress", "frontier.route_construction.progress", "frontier.route_construction.return_progress",
            "frontier.route_maintenance.scan", "frontier.route_maintenance.assembly_progress",
            "frontier.route_maintenance.progress", "frontier.route_maintenance.return_progress",
            "frontier.route_patrol.start", "frontier.route_patrol.progress"); }
    private static Set<String> serviceWorkSchedules() { return types("frontier.decontamination.scan"); }
    private static Set<String> strategySchedules() { return types(
            "frontier.objective.review", "frontier.objective.stock_reconsider", "frontier.objective.reconsider", "frontier.objective.assault"); }

    /**
     * Explicit durable output contract for each owner. These are intentionally individual wire
     * type IDs, not domain-set unions: adding a payload to another reducer cannot silently make
     * it legal for an existing planner to emit it.
     */
    private static Set<String> emissions(String processId) {
        return switch (processId) {
            case "kernel-schedule" -> KERNEL;
            case "physical-observation" -> union(DefenderEquipmentReturnVisitProcessModule.TYPES, types(IndependentContainerSlotChanged.TYPE,
                    "frontier.physical_custody_unresolved", "frontier.reference_mutation_closed", "frontier.reference_mutation_observed",
                    "frontier.container_player_edit_observed", "frontier.resource_storage_adopted", "frontier.resource_storage_declared", "frontier.resource_storage_policy_changed",
                    "frontier.ground_resource_destroyed", "frontier.ground_resource_player_withdrawal",
                    "kernel.reconsideration_requested",
                    "frontier.physical_custody_checkpointed", "frontier.physical_custody_released",
                    "kernel.schedule_created", "kernel.schedule_cancelled", "kernel.schedule_consumed", "kernel.schedule_rescheduled",
                    // A witnessed block change checkpoints only a resident whose retained COLD route crosses it.
                    "frontier.resident_meal_cold_step",
                    "frontier.actor_movement_cold_advanced",
                    "frontier.structure_cell_observed", "frontier.physical_delta_observed", "frontier.physical_deltas_observed", "frontier.physical_intent_prepared", "frontier.physical_intent_transition", "frontier.structure_damaged",
                    "frontier.resource_deposited", "frontier.fungible_stack_layout_observed", "frontier.fungible_resource_handoff_observed", "frontier.fungible_stock_departure_observed", "frontier.fungible_stock_contribution_observed",
                    "frontier.fungible_stack_bindings_released", "frontier.exact_item_custody_changed", "frontier.exact_item_destroyed",
                    "frontier.inventory_conflict_observed",
                    "frontier.container_surface_transition", "frontier.route_construction_material_loaded",
                    "frontier.route_maintenance_material_loaded",
                    "frontier.resident_born", "frontier.resident_migrated",
                    "frontier.resident_migration_started", "frontier.resident_migration_advanced", "frontier.resident_migration_rejoin_advanced", "frontier.resident_transit_advanced", "frontier.resident_migration_blocked",
                    "frontier.resident_migration_resumed", "frontier.resident_birth_started", "frontier.resident_birth_cancelled", "frontier.settlement_provision_started",
                    "frontier.settlement_provision_started_v2", "frontier.settlement_provision_consumed", "frontier.settlement_provision_resolved",
                    "frontier.resident_health_transition", "frontier.settlement_quarantine_transition", "frontier.medical_treatment_started",
                    "frontier.medical_treatment_transition", "frontier.company_registered", "frontier.employment_contract_opened",
                    "frontier.employment_contract_terminated", "frontier.market_demand_opened", "frontier.market_quote_published", "frontier.market_work_order_accepted",
                    "frontier.market_work_order_cancelled", "frontier.market_demand_expired", "frontier.market_demand_cancelled", "frontier.production_started",
                    "frontier.production_completed", "frontier.production_blocked", "frontier.settlement_infection_observed", "frontier.settlement_work_policy_changed", "frontier.strategic_objective_selected",
                    "frontier.strategic_task_planned", "frontier.strategic_task_transition", "frontier.scene_lease_transition",
                    "frontier.production_work_scene_preparation_aborted", "frontier.production_work_scene_finalized"));
            case "replica-custody" -> union(REPLICA_CUSTODY, types("kernel.schedule_created"));
            case "ambient-actors" -> types(
                    "kernel.schedule_created", "kernel.schedule_cancelled", "kernel.schedule_consumed", "kernel.schedule_rescheduled",
                    "frontier.ambient_body_confirmed", "frontier.ambient_lease_prepared", "frontier.ambient_lease_released",
                    "frontier.ambient_lease_transition", "frontier.ambient_lease_restart_absence_observed", "frontier.company_registered", "frontier.employment_contract_opened", "frontier.employment_contract_terminated",
                    "frontier.market_demand_opened", "frontier.market_quote_published", "frontier.market_work_order_accepted", "frontier.market_work_order_cancelled",
                    "frontier.market_demand_expired", "frontier.market_demand_cancelled", "frontier.production_started", "frontier.production_completed", "frontier.production_blocked");
            case "scene-lifecycle" -> types(
                    "kernel.reconsideration_requested",
                    "kernel.schedule_created", "kernel.schedule_cancelled", "kernel.schedule_consumed", "kernel.schedule_rescheduled",
                    "frontier.scene_lease_transition",
                    "frontier.scene_lease_released_v2", "frontier.scene_lease_recovery_unresolved", "frontier.scene_lease_recovery_revoked", "frontier.settlement_assault_scene_lease_prepared",
                    "frontier.settlement_assault_scene_lease_handoff", "frontier.engineering_work_scene_lease_prepared", "frontier.engineering_work_scene_lease_handoff",
                    // The shared release executor owns the physical confirmation of every typed
                    // scene.  A blocked production scene therefore finalizes through this
                    // scene-owned release command, while Economy remains the only reducer.
                    "frontier.production_work_scene_finalized",
                    "frontier.structure_cell_observed", "frontier.physical_delta_observed", "frontier.physical_deltas_observed", "frontier.physical_intent_prepared", "frontier.physical_intent_transition",
                    "frontier.structure_damaged", "frontier.resource_deposited", "frontier.exact_item_custody_changed", "frontier.exact_item_destroyed",
                    "frontier.inventory_conflict_observed", "frontier.container_surface_transition", "frontier.settlement_infection_observed",
                    "frontier.settlement_work_policy_changed", "frontier.strategic_objective_selected", "frontier.strategic_task_planned", "frontier.strategic_task_transition", "frontier.company_registered",
                    "frontier.employment_contract_opened", "frontier.employment_contract_terminated", "frontier.market_demand_opened", "frontier.market_quote_published",
                    "frontier.market_work_order_accepted", "frontier.market_work_order_cancelled", "frontier.market_demand_expired", "frontier.market_demand_cancelled",
                    "frontier.production_started", "frontier.production_completed", "frontier.production_blocked", "frontier.infection_changed", "frontier.hive_growth_started",
                    "frontier.hive_growth_biomass_consumed", "frontier.hive_growth_completed", "frontier.hive_growth_blocked", "frontier.hive_nutrient_transfer_started",
                    "frontier.hive_nutrient_transfer_advanced", "frontier.hive_nutrient_transfer_completed", "frontier.hive_nutrient_transfer_blocked",
                    "frontier.hive_nutrient_transfer_endpoint_prepared", "frontier.hive_territory_observed",
                    "frontier.hive_settlement_observed", "frontier.hive_doctrine_selected", "frontier.scout_patrol_advanced", "frontier.scout_patrol_started",
                    "frontier.settlement_assault_started",
                    "frontier.settlement_assault_attacker_advanced", "frontier.settlement_assault_formation_observed",
                    "frontier.settlement_assault_march_issue_observed",
                    "frontier.settlement_assault_transition", "frontier.settlement_assault_strike", "frontier.settlement_assault_resolved",
                    "frontier.hive_mobilization_started", "frontier.hive_mobilization_departed");
            case "population" -> union(SeatProcessModule.TYPES, DefenderEquipmentReturnVisitProcessModule.TYPES, types(
                    "kernel.reconsideration_requested", "frontier.reference_mutation_closed",
                    "kernel.schedule_created", "kernel.schedule_cancelled", "kernel.schedule_consumed", "kernel.schedule_rescheduled",
                    "frontier.actor_movement_interrupted", "frontier.actor_movement_started", "frontier.actor_execution_resumed",
                    "frontier.actor_presence_started",
                    "frontier.resident_born", "frontier.resident_migrated", "frontier.resident_migration_started", "frontier.resident_migration_advanced", "frontier.resident_migration_rejoin_advanced",
                    "frontier.resident_transit_advanced", "frontier.resident_migration_blocked", "frontier.resident_migration_resumed", "frontier.resident_birth_started",
                    "frontier.resident_birth_cancelled", "frontier.settlement_provision_started", "frontier.settlement_provision_started_v2", "frontier.settlement_provision_consumed",
                    "frontier.settlement_provision_resolved", "frontier.resident_starvation_integrated", "frontier.resident_need_integrated", "frontier.resident_metabolism_changed", "frontier.resident_work_modifiers_changed",
                    "frontier.resident_meal_started", "frontier.resident_meal_cold_step", "frontier.resident_meal_grounded", "frontier.resident_meal_hot_arrived",
                    "frontier.resident_meal_hot_effect_prepared", "frontier.resident_meal_hot_effect_cancelled", "frontier.resident_meal_hot_effect_observed",
                    "frontier.resident_meal_resource_effect_observed",
                    "frontier.resident_meal_portion_disposition_observed",
                    "frontier.resident_meal_hot_hand_materialized", "frontier.resident_meal_hot_hand_released",
                    "frontier.resident_meal_hot_access_cleared", "frontier.resident_meal_clearance_required", "frontier.resident_meal_dining_required", "frontier.resident_meal_entrance_requested",
                    "frontier.resident_meal_seat_reselected", "frontier.resident_meal_cold_seat_reselected", "frontier.resident_meal_approach_required",
                    "frontier.resident_health_transition", "frontier.settlement_quarantine_transition",
                    "frontier.medical_treatment_started", "frontier.medical_treatment_transition",
                    "frontier.medical_treatment_scene_lease_prepared", "frontier.medical_treatment_scene_lease_handoff", "frontier.structure_cell_observed", "frontier.physical_delta_observed", "frontier.physical_deltas_observed",
                    "frontier.physical_intent_prepared", "frontier.physical_intent_transition", "frontier.structure_damaged", "frontier.resource_deposited",
                    "frontier.exact_item_custody_changed", "frontier.exact_item_destroyed", "frontier.inventory_conflict_observed", "frontier.container_surface_transition"));
            case "actor-movement" -> union(ResidentRoutineProcessModule.TYPES, types("frontier.actor_movement_grounded", "frontier.actor_movement_cold_advanced", "frontier.actor_movement_hot_observed", "frontier.actor_movement_interrupted",
                    "frontier.actor_movement_cold_route_started", "kernel.reconsideration_requested",
                    "kernel.schedule_created", "kernel.schedule_cancelled", "kernel.schedule_consumed", "kernel.schedule_rescheduled"));
            case "economy" -> types(
                    "frontier.actor_movement_started", "frontier.actor_movement_interrupted",
                    "kernel.reconsideration_requested", "frontier.reference_mutation_closed",
                    "kernel.schedule_created", "kernel.schedule_cancelled", "kernel.schedule_consumed", "kernel.schedule_rescheduled",
                    "frontier.company_registered", "frontier.employment_contract_opened", "frontier.employment_contract_terminated", "frontier.market_demand_opened",
                    "frontier.market_quote_published", "frontier.market_work_order_accepted", "frontier.market_relationship_incident_recorded", "frontier.market_work_order_cancelled", "frontier.market_demand_expired",
                    "frontier.market_demand_cancelled", "frontier.production_started", "frontier.production_completed", "frontier.fungible_production_completed",
                    "frontier.production_work_progressed", "frontier.production_work_traversal_advanced", "frontier.production_cold_work_advanced",
                    "frontier.bakery_cold_step", "frontier.bakery_input_reallocated", "frontier.bakery_storage_retargeted", "frontier.bakery_hot_effect_prepared",
                    "frontier.bakery_hot_effect_observed", "frontier.bakery_retired_effect_observed", "frontier.bakery_death_settled", "frontier.bakery_hot_delivery_aborted",
                "frontier.bakery_work_changed", "frontier.bakery_hot_hand_release",
                    "frontier.bakery_hot_hand_materialized", "frontier.bakery_hot_block_changed", "frontier.bakery_scene_reconciled",
                    "frontier.bakery_station_scene_reconciled", "frontier.production_work_traversal_blocked",
                    "frontier.production_work_scene_lease_prepared", "frontier.production_work_scene_lease_handoff",
                    "frontier.production_work_scene_preparation_aborted", "frontier.production_work_scene_finalized", "frontier.production_blocked", "frontier.production_interrupted",
                    "frontier.scene_lease_transition",
                    "frontier.structure_cell_observed", "frontier.physical_delta_observed", "frontier.physical_deltas_observed", "frontier.physical_intent_prepared", "frontier.physical_intent_transition", "frontier.structure_damaged",
                    "frontier.resource_deposited", "frontier.exact_item_custody_changed", "frontier.exact_item_destroyed", "frontier.inventory_conflict_observed",
                    "frontier.container_surface_transition", "frontier.settlement_infection_observed", "frontier.settlement_work_policy_changed", "frontier.strategic_objective_selected",
                    "frontier.strategic_task_planned", "frontier.strategic_task_transition");
            case "resource-sites" -> types(
                    "kernel.reconsideration_requested",
                    "kernel.schedule_created", "kernel.schedule_cancelled", "kernel.schedule_consumed", "kernel.schedule_rescheduled",
                    "frontier.resource_site_growth_advanced", "frontier.resource_site_preparation_started", "frontier.resource_site_prepared",
                    "frontier.resource_site_harvest_started", "frontier.resource_site_harvest_crop_prepared", "frontier.field_equipment_changed",
                    "frontier.harvest_death_settled", "frontier.harvest_retired_effect_observed", "frontier.harvest_retired_delivery_observed", "frontier.harvest_retired_hand_observed", "frontier.resource_site_harvest_progressed",
                    "frontier.resource_site_harvest_cold_work_completed", "frontier.resource_site_harvest_work_acknowledged", "frontier.resource_site_harvest_cold_traversal_advanced", "frontier.resource_site_harvest_cold_goal_advanced",
                    "frontier.resource_site_harvest_cold_goal_held", "frontier.resource_site_harvest_returned", "frontier.resource_site_harvest_work_suspended",
                    "frontier.resource_site_harvest_segment_renewed", "frontier.resource_site_harvest_blocked_cell_skipped", "frontier.resource_site_harvest_immature_cell_skipped", "frontier.resource_site_harvest_work_changed",
                    "frontier.resource_site_harvest_target_retargeted", "frontier.resource_site_harvest_route_blocked",
                    "frontier.resource_site_harvest_storage_retargeted",
                    "frontier.resource_site_harvest_batch_prepared", "frontier.resource_site_harvest_batch_delivered",
                    "frontier.resource_site_harvest_scene_reconciled",
                    "frontier.resource_site_harvest_effect_reconciled",
                    "frontier.resource_site_harvest_hand_projected",
                    "frontier.resource_site_harvest_hand_release",
                    "frontier.resource_site_harvest_hot_traversal_advanced", "frontier.resource_site_harvest_hot_goal_arrived", "frontier.resource_site_harvest_scene_lease_prepared",
                    "frontier.resource_site_harvest_scene_preparation_aborted",
                    "frontier.resource_site_harvest_scene_lease_handoff",
                    "frontier.resource_site_conflict_observed", "frontier.resource_field_cell_observed", "frontier.resource_field_work_access_observed",
                    "frontier.resource_field_world_change_held", "frontier.resource_field_world_change_acknowledged",
                    "frontier.resource_field_foreign_change_held", "frontier.resource_field_foreign_cell_observed",
                    "frontier.resource_field_foreign_change_acknowledged",
                    "frontier.resource_field_player_break_prepared",
                    "frontier.structure_cell_observed", "frontier.physical_delta_observed", "frontier.physical_deltas_observed", "frontier.physical_intent_prepared", "frontier.physical_intent_transition", "frontier.structure_damaged",
                    "frontier.resource_deposited", "frontier.exact_item_custody_changed", "frontier.exact_item_destroyed", "frontier.inventory_conflict_observed",
                    "frontier.container_surface_transition", "frontier.settlement_infection_observed", "frontier.settlement_work_policy_changed", "frontier.strategic_objective_selected",
                    "frontier.strategic_task_planned", "frontier.strategic_task_transition");
            case "hive" -> types(
                    "frontier.actor_presence_started",
                    "kernel.schedule_created", "kernel.schedule_cancelled", "kernel.schedule_consumed", "kernel.schedule_rescheduled",
                    "frontier.infection_changed", "frontier.hive_growth_started", "frontier.hive_growth_biomass_consumed", "frontier.hive_growth_completed",
                    "frontier.hive_growth_blocked", "frontier.hive_nutrient_transfer_started", "frontier.hive_nutrient_transfer_advanced",
                    "frontier.hive_nutrient_transfer_completed", "frontier.hive_nutrient_transfer_blocked", "frontier.hive_nutrient_transfer_endpoint_prepared",
                    "frontier.hive_territory_observed", "frontier.hive_settlement_observed", "frontier.hive_doctrine_selected",
                    "frontier.scout_patrol_advanced", "frontier.scout_patrol_started", "frontier.settlement_assault_started",
                    "frontier.settlement_assault_attacker_advanced", "frontier.settlement_assault_formation_observed", "frontier.settlement_assault_march_issue_observed", "frontier.settlement_assault_transition",
                            "frontier.settlement_assault_strike",
                    "frontier.settlement_assault_resolved", "frontier.deferred_aftermath_prepared", "frontier.deferred_aftermath_resolved",
                    "frontier.hive_mobilization_started", "frontier.hive_mobilization_release_started",
                    "frontier.hive_mobilization_cocoon_released", "frontier.hive_mobilization_assembly_advanced", "frontier.hive_mobilization_return_advanced", "frontier.hive_mobilization_departed", "frontier.hive_mobilization_conflicted",
                    "frontier.production_interrupted",
                    "frontier.structure_cell_observed", "frontier.physical_delta_observed", "frontier.physical_deltas_observed", "frontier.physical_intent_prepared", "frontier.physical_intent_transition", "frontier.structure_damaged",
                    "frontier.resource_deposited", "frontier.exact_item_custody_changed", "frontier.exact_item_destroyed", "frontier.inventory_conflict_observed",
                    "frontier.container_surface_transition", "frontier.settlement_infection_observed", "frontier.settlement_work_policy_changed", "frontier.strategic_objective_selected",
                    "frontier.strategic_task_planned", "frontier.strategic_task_transition");
            case "infrastructure" -> types(
                    "kernel.schedule_created", "kernel.schedule_cancelled", "kernel.schedule_consumed", "kernel.schedule_rescheduled",
                    "frontier.route_construction_started", "frontier.route_construction_material_loaded", "frontier.route_topology_cutover",
                    "frontier.route_construction_assembly_started", "frontier.route_construction_assembly_advanced",
            "frontier.route_construction_assembly_approach_planned",
                    "frontier.route_maintenance_started", "frontier.route_maintenance_material_loaded",
                    "frontier.route_maintenance_assembly_started", "frontier.route_maintenance_assembly_advanced",
            "frontier.route_maintenance_assembly_approach_planned", "frontier.route_maintenance_closed",
                    "frontier.route_patrol_started", "frontier.route_patrol_spatial_planned", "frontier.route_patrol_formation_advanced",
                    "frontier.route_patrol_formation_observed", "frontier.route_patrol_obstruction_confirmed",
                    "frontier.route_patrol_failed", "frontier.route_patrol_blocked",
                    "frontier.route_patrol_scene_lease_prepared", "frontier.route_patrol_scene_lease_handoff",
                    "frontier.structure_cell_observed", "frontier.physical_delta_observed", "frontier.physical_deltas_observed", "frontier.physical_intent_prepared", "frontier.physical_intent_transition", "frontier.structure_damaged",
                    "frontier.resource_deposited", "frontier.exact_item_custody_changed", "frontier.exact_item_destroyed", "frontier.inventory_conflict_observed",
                    "frontier.container_surface_transition", "frontier.resident_born", "frontier.resident_migrated",
                    "frontier.resident_migration_started", "frontier.resident_migration_advanced", "frontier.resident_migration_rejoin_advanced", "frontier.resident_transit_advanced", "frontier.resident_migration_blocked",
                    "frontier.resident_migration_resumed", "frontier.resident_birth_started", "frontier.resident_birth_cancelled", "frontier.settlement_provision_started",
                    "frontier.settlement_provision_started_v2", "frontier.settlement_provision_consumed", "frontier.settlement_provision_resolved",
                    "frontier.resident_health_transition", "frontier.settlement_quarantine_transition", "frontier.medical_treatment_started", "frontier.medical_treatment_transition", "frontier.settlement_infection_observed",
                    "frontier.settlement_work_policy_changed", "frontier.strategic_objective_selected", "frontier.strategic_task_planned", "frontier.strategic_task_transition");
            case "settlement-service-work" -> types(
                    "kernel.schedule_created", "kernel.schedule_cancelled", "kernel.schedule_consumed", "kernel.schedule_rescheduled",
                    "frontier.settlement_service_work_started", "frontier.settlement_service_work_scene_lease_prepared",
                    "frontier.settlement_service_work_scene_lease_handoff", "frontier.settlement_service_work_traversal_advanced",
                    "frontier.settlement_service_work_traversal_blocked", "frontier.settlement_service_work_progressed",
                    "frontier.scene_lease_transition", "frontier.strategic_task_transition");
            case "strategy" -> types(
                    "kernel.reconsideration_requested",
                    "frontier.actor_presence_started",
                    // Registered policy expansion delegates admission to the corresponding family owner.
                    "frontier.resource_site_harvest_started", "frontier.production_started",
                    "kernel.schedule_created", "kernel.schedule_cancelled", "kernel.schedule_consumed", "kernel.schedule_rescheduled",
                    "frontier.resident_born", "frontier.resident_migrated", "frontier.resident_migration_started", "frontier.resident_migration_advanced", "frontier.resident_migration_rejoin_advanced",
                    "frontier.resident_transit_advanced", "frontier.resident_migration_blocked", "frontier.resident_migration_resumed", "frontier.resident_birth_started",
                    "frontier.resident_birth_cancelled", "frontier.settlement_provision_started", "frontier.settlement_provision_started_v2", "frontier.settlement_provision_consumed",
                    "frontier.settlement_provision_resolved", "frontier.resident_health_transition", "frontier.settlement_quarantine_transition", "frontier.medical_treatment_started", "frontier.medical_treatment_transition",
                    "frontier.physical_intent_prepared",
                    "frontier.settlement_infection_observed", "frontier.settlement_work_policy_changed", "frontier.strategic_objective_selected", "frontier.strategic_task_planned", "frontier.strategic_task_transition",
                    "frontier.infection_changed", "frontier.hive_growth_started", "frontier.hive_growth_biomass_consumed", "frontier.hive_growth_completed",
                    "frontier.hive_growth_blocked", "frontier.hive_nutrient_transfer_started", "frontier.hive_nutrient_transfer_advanced",
                    "frontier.hive_nutrient_transfer_completed", "frontier.hive_nutrient_transfer_blocked", "frontier.hive_nutrient_transfer_endpoint_prepared",
                    "frontier.hive_territory_observed", "frontier.hive_settlement_observed", "frontier.hive_doctrine_selected",
                    "frontier.scout_patrol_advanced", "frontier.scout_patrol_started", "frontier.settlement_assault_started",
                    "frontier.settlement_assault_attacker_advanced", "frontier.settlement_assault_formation_observed",
                    "frontier.settlement_assault_march_issue_observed", "frontier.settlement_assault_transition",
                    "frontier.settlement_assault_strike", "frontier.settlement_assault_resolved",
                    "frontier.company_registered", "frontier.employment_contract_opened", "frontier.employment_contract_terminated", "frontier.market_demand_opened",
                    "frontier.market_quote_published", "frontier.market_work_order_accepted", "frontier.market_work_order_cancelled", "frontier.market_demand_expired",
                    "frontier.market_demand_cancelled", "frontier.production_started", "frontier.production_completed", "frontier.production_blocked");
            default -> throw new IllegalArgumentException("unknown process emission contract: " + processId);
        };
    }
    private static FrontierWorldProcessModule module(String processId) {
        FrontierWorldProcessModule module = MODULES.get(processId);
        if (module == null) throw new IllegalArgumentException("no Frontier world process module for: " + processId);
        return module;
    }
    static PhysicalIntentLifecycleCapabilities physicalLifecycles() { return PHYSICAL_LIFECYCLES; }
}
