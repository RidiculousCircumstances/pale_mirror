package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.List;
import java.util.Set;

/** The one explicit v3 physical execution composition. */
final class FrontierV3PhysicalExecutors {
    private static final FrontierV3PhysicalExecutorRegistry REGISTRY = compose();
    private static FrontierV3PhysicalExecutorRegistry compose() {
        // Native observation/body/pose service is independent of economic rounds.
        // Its producers still require the exact current body, execution, equipment,
        // interaction fences and operation receipts; an earlier projection/issue
        // invocation is not authority. Chest custody observers independently verify
        // actual marked blocks. Custody/effect recovery edges stay in ORDINARY.
        var stages = new java.util.ArrayList<>(List.of(
            independent("owned-resident-bodies", FrontierV3PhysicalExecutorRegistry.Stage.ACTOR, Set.of(), "owned-resident-body-effect", (level, runtime) -> {
                FrontierV3NativeBodyResidence.restore(level);
                var bodies = FrontierV3PersistentHosts.bodies(level);
                if (bodies != null) bodies.advance(level, runtime, new FrontierV3PhysicalTransitionBudget(1_000_000L, System::nanoTime), 16);
            }),
            independent("owned-resource-stock", FrontierV3PhysicalExecutorRegistry.Stage.CUSTODY, Set.of("owned-resident-bodies"), "owned-resource-layout", (level, runtime) -> {
                var stock = FrontierV3PersistentHosts.stockObservation(level);
                if (stock != null) stock.advance(level,new FrontierV3PhysicalTransitionBudget(1_000_000L,System::nanoTime),4);
            }),
            independent("owned-security", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("owned-resident-bodies", "owned-resource-stock"), "owned-security-effect", (level, runtime) -> {
                FrontierV3ConfirmedNativeEvent.tickIndependent(level);
                var security = FrontierV3PersistentHosts.security(level); if (security != null) security.tick(level, runtime);
            }),
            independent("owned-stock-disruptions", FrontierV3PhysicalExecutorRegistry.Stage.CUSTODY, Set.of("owned-resident-bodies","owned-resource-stock"), "owned-stock-native", (level,runtime)-> {
                var stock=FrontierV3PersistentHosts.stockNative(level);
                if(stock!=null)stock.advance(level,new FrontierV3PhysicalTransitionBudget(1_000_000L,System::nanoTime),8);
            }),
            independent("owned-exact-toss", FrontierV3PhysicalExecutorRegistry.Stage.CUSTODY, Set.of("owned-resident-bodies"), "owned-exact-toss", (level,runtime)-> {
                var toss=FrontierV3PersistentHosts.exactToss(level);
                if(toss!=null)toss.advance(level,new FrontierV3PhysicalTransitionBudget(1_000_000L,System::nanoTime),8);
            }),
            independent("owned-exact-menu-move", FrontierV3PhysicalExecutorRegistry.Stage.CUSTODY, Set.of("owned-resident-bodies"), "owned-exact-menu-move", (level,runtime)-> {
                var move=FrontierV3PersistentHosts.exactMenuMove(level);
                if(move!=null)move.advance(level,new FrontierV3PhysicalTransitionBudget(1_000_000L,System::nanoTime),8);
            }),
            independent("owned-exact-ground-loss", FrontierV3PhysicalExecutorRegistry.Stage.CUSTODY, Set.of("owned-resident-bodies"), "owned-exact-loss", (level,runtime)-> {
                var loss=FrontierV3PersistentHosts.exactLoss(level);
                if(loss!=null)loss.advance(level,new FrontierV3PhysicalTransitionBudget(1_000_000L,System::nanoTime),8);
            }),
            independent("owned-exact-pickup", FrontierV3PhysicalExecutorRegistry.Stage.CUSTODY, Set.of("owned-resident-bodies"), "owned-exact-pickup", (level,runtime)-> {
                var pickup=FrontierV3PersistentHosts.exactPickup(level);
                if(pickup!=null)pickup.advance(level,new FrontierV3PhysicalTransitionBudget(1_000_000L,System::nanoTime),8);
            }),
            responsive("confirmed-native-events", FrontierV3PhysicalExecutorRegistry.Stage.OBSERVATION, Set.of(), "confirmed-native-events", FrontierV3ConfirmedNativeEvent::tick),
            executor("meal-departure-recovery", FrontierV3PhysicalExecutorRegistry.Stage.OBSERVATION, Set.of(), "meal-departure-recovery", FrontierV3ResidentMealDepartureRecovery::tick),
            executor("field-equipment-recovery", FrontierV3PhysicalExecutorRegistry.Stage.OBSERVATION, Set.of(), "field-equipment-recovery", FrontierV3FieldEquipmentExecutor::recoverDeparture),
            executor("forest-generation", FrontierV3PhysicalExecutorRegistry.Stage.OBSERVATION, Set.of(), "forest-generation-observation", FrontierV3ForestryObservation::tick),
            executor("navigation-geometry", FrontierV3PhysicalExecutorRegistry.Stage.OBSERVATION, Set.of(), "navigation-geometry", FrontierV3NavigationObservation::tick),
            executor("storage-adoption", FrontierV3PhysicalExecutorRegistry.Stage.OBSERVATION, Set.of(), "storage-admission", FrontierV3StorageAdoption::tick),
            executor("production-station-adoption", FrontierV3PhysicalExecutorRegistry.Stage.OBSERVATION, Set.of("storage-adoption"), "production-station-admission", FrontierV3ProductionStationAdoption::tick),
            executor("physical-observation", FrontierV3PhysicalExecutorRegistry.Stage.OBSERVATION, Set.of("production-station-adoption"), "physical-delta", FrontierV3PhysicalObservationExecutor::tick),
            executor("explosion-observation", FrontierV3PhysicalExecutorRegistry.Stage.OBSERVATION, Set.of("physical-observation"), "explosion-observation", FrontierV3ExplosionExecutor::tick),

            preparation("graybox-projection", FrontierV3PhysicalExecutorRegistry.Stage.PROJECTION, Set.of("physical-observation"), "graybox-projection", FrontierV3AftermathOwnerComposition::projection),
            preparation("resource-site-projection", FrontierV3PhysicalExecutorRegistry.Stage.PROJECTION, Set.of("graybox-projection"), "resource-site-projection", FrontierV3ResourceSiteExecutor::tick),
            preparation("worksite-projection", FrontierV3PhysicalExecutorRegistry.Stage.PROJECTION, Set.of("graybox-projection"), "worksite-projection", FrontierV3WorksiteProjection::tick),
            executor("decontamination-projection", FrontierV3PhysicalExecutorRegistry.Stage.PROJECTION, Set.of("resource-site-projection"), "decontamination-projection", FrontierV3DecontaminationExecutor::tick),
            executor("infection-overlay-projection", FrontierV3PhysicalExecutorRegistry.Stage.PROJECTION, Set.of("decontamination-projection"), "infection-overlay-projection", FrontierV3InfectionOverlayExecutor::tick),
            executor("object-boards", FrontierV3PhysicalExecutorRegistry.Stage.PROJECTION, Set.of("infection-overlay-projection"), "object-board-projection", FrontierV3ObjectBoardExecutor::tick),

            // Opening a claimed cocoon is a durable, non-replayable physical effect.  It must
            // not masquerade as desired-state projection merely because the object began as a
            // graybox cell.
            executor("hive-cocoon-mobilization", FrontierV3PhysicalExecutorRegistry.Stage.RELEASE, Set.of("object-boards"), "hive-cocoon-mobilization", FrontierV3HiveMobilizationExecutor::tick),

            responsive("pedestrian-courtesy", FrontierV3PhysicalExecutorRegistry.Stage.ACTOR, Set.of("confirmed-native-events"), "pedestrian-courtesy", FrontierV3PedestrianCourtesy::tick),
            responsive("ambient-actors", FrontierV3PhysicalExecutorRegistry.Stage.ACTOR, Set.of("pedestrian-courtesy"), "ambient-actor-leases", FrontierV3AmbientActorExecutor::tick),

            executor("inventory-observation", FrontierV3PhysicalExecutorRegistry.Stage.CUSTODY, Set.of(), "inventory-custody-observation", FrontierV3InventoryObservationExecutor::tick),

            // A RUNNING production transformation may have changed one exact owned chest slot
            // before a restart persisted its canonical receipt.  Reconcile that durable
            // physical effect before the generic surface drift audit: otherwise the audit
            // mistakes its own known recovery window for player/world tampering.
            executor("forestry-effects", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("inventory-observation"), "forestry-effects", FrontierV3ForestryExecutor::tick),
            executor("extraction-effects", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("inventory-observation"), "extraction-effects", FrontierV3ExtractionExecutor::tick),
            executor("production-transformation", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("extraction-effects"), "production-transformation-effect", FrontierV3ProductionTransformationExecutor::tick),
            executor("production-station-recipes", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,
                    Set.of("production-transformation"), "production-station-recipe-effect", FrontierV3ProductionStationRecipeExecutor::tick),
            // Resume an already-fenced farmer hand/chest pair before any generic observer
            // can misclassify its crash window as an unrelated fungible or reference drift.
            executor("resource-site-delivery", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,
                    Set.of("production-transformation"), "resource-site-hand-depot-delivery", FrontierV3ResourceSiteDeliveryExecutor::tick),
            executor("expedition-supplies", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,
                    Set.of("resource-site-delivery"), "expedition-supply-interaction", FrontierV3ExpeditionSupplyExecutor::tick),
            // A restart can retain an ordinary player/container split in vanilla storage before
            // its typed handoff reaches the canonical WAL.  Read that fenced HOT evidence
            // before the generic surface audit: the latter only knows the older canonical
            // layout and would otherwise mark the source CONFLICT, permanently hiding the
            // one recoverable player departure.
            executor("fungible-resource-observation", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,
                    Set.of("resource-site-delivery", "expedition-supplies", "production-station-recipes", "forestry-effects"), "fungible-resource-custody-observation", FrontierV3FungibleResourceObservationExecutor::tick),
            // The generic audit has two independently durable predecessors: a
            // RUNNING production receipt and a fungible HOT handoff recovered
            // from physical storage.  Keep both graph edges explicit so a
            // later executor insertion cannot turn either recovery order into
            // incidental declaration order.
            executor("container-removal", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,
                    Set.of("fungible-resource-observation"), "container-removal", FrontierV3ContainerRemovalExecutor::tick),
            executor("container-surfaces", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,
                    Set.of("production-transformation", "container-removal"),
                    "container-surface-effect", FrontierV3ContainerSurfaceExecutor::tick),
            executor("reference-container-custody", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("container-removal"), "reference-container-custody", FrontierV3ReferenceContainerCustodyExecutor::tick),
            executor("shipment-resource-effects", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,
                    Set.of("reference-container-custody", "container-surfaces", "production-station-fuel"), "shipment-resource-effect", FrontierV3ShipmentPhysicalExecutor::tick),
            executor("production-station-fuel", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,
                    Set.of("reference-container-custody", "container-surfaces"), "production-station-fuel", FrontierV3ProductionStationFuelExecutor::tick),
            executor("resource-site-deferred-receipt", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,
                    Set.of("reference-container-custody", "shipment-resource-effects"), "resource-site-deferred-receipt", FrontierV3ResourceSiteDeliveryExecutor::confirmDeferredOne),
            // Harvest changes both one PM-owned field and its exact chest slot, so it is an
            // effect after the container owner has established ACTIVE provenance, not projection.
            executor("hive-nutrient-endpoints", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("resource-site-deferred-receipt"), "hive-nutrient-endpoint-effect", FrontierV3HiveNutrientEndpointExecutor::tick),
            executor("defender-equipment-issue", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("hive-nutrient-endpoints"), "defender-equipment-issue-effect", FrontierV3EquipmentIssueExecutor::tick),
            executor("settlement-service-input-issue", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("defender-equipment-issue"), "settlement-service-input-issue-effect", FrontierV3SettlementServiceInputIssueExecutor::tick),
            executor("settlement-service-decontamination", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,
                    Set.of("settlement-service-input-issue"), "settlement-service-decontamination-effect",
                    FrontierV3SettlementServiceDecontaminationExecutor::tick),
            responsive("security-perception", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("ambient-actors"), "security-perception", FrontierV3SecurityExecutor::tick),
            responsive("evasion-perception", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("security-perception"), "evasion-perception", FrontierV3EvasionObserver::tick),
            executor("rest-place",FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,Set.of("clinical-healing"),"rest-place",FrontierV3RestPlaceExecutor::tick),
            responsive("seat-contact",FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,Set.of("evasion-perception"),"seat-contact",FrontierV3SeatExecutor::tick),
            responsive("resident-routines",FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,Set.of("seat-contact"),"resident-routine-admission",FrontierV3ResidentRoutineExecutor::tick),
            executor("clinical-supply",FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,Set.of("defender-equipment-issue"),"clinical-supply",FrontierV3ClinicalSupplyExecutor::tick),
            executor("clinical-treatment",FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,Set.of("clinical-supply"),"clinical-treatment",FrontierV3ClinicalTreatmentExecutor::tick),
            executor("clinical-healing",FrontierV3PhysicalExecutorRegistry.Stage.EFFECT,Set.of("clinical-treatment"),"clinical-healing",FrontierV3ClinicalHealingExecutor::tick),
            executor("guard-ammunition", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("defender-equipment-issue"), "guard-ammunition", FrontierV3GuardAmmunitionExecutor::tick),
            responsive("combat-ranged", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("security-perception"), "combat-ranged", FrontierV3RangedCombatExecutor::tick),
            responsive("combat-melee", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("security-perception"), "combat-melee", FrontierV3CombatExecutor::tick),
            executor("defender-equipment-return", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("settlement-service-decontamination"), "defender-equipment-return-effect", FrontierV3EquipmentReturnExecutor::tick),
            executor("exact-item-consumption", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("production-transformation", "hive-nutrient-endpoints"), "exact-item-consumption-effect", FrontierV3ExactItemConsumptionExecutor::tick),
            executor("player-native-inputs", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("navigation-geometry", "exact-item-consumption"), "player-native-inputs", FrontierV3PlayerNativeInputs::tick),
            executor("structural-repair", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("player-native-inputs"), "structural-repair-effect", FrontierV3StructuralRepairExecutor::tick),
            executor("route-construction", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("structural-repair"), "route-construction-effect", FrontierV3RouteConstructionExecutor::tick),
            executor("route-maintenance", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("route-construction"), "route-maintenance-effect", FrontierV3RouteMaintenanceExecutor::tick),
            executor("deferred-aftermath", FrontierV3PhysicalExecutorRegistry.Stage.EFFECT, Set.of("route-maintenance"), "deferred-aftermath-effect", FrontierV3AftermathOwnerComposition::aftermath)
        ));
        stages.addAll(FrontierV3SceneBehaviorRegistry.registry().physicalStages());
        return new FrontierV3PhysicalExecutorRegistry(stages);
    }

    private FrontierV3PhysicalExecutors() { }

    static FrontierV3PhysicalExecutorRegistry registry() { return REGISTRY; }

    private static FrontierV3PhysicalExecutorRegistry.Definition independent(String id, FrontierV3PhysicalExecutorRegistry.Stage stage,
            Set<String> dependencies, String writeKind, FrontierV3PhysicalExecutorRegistry.Tick tick) {
        return new FrontierV3PhysicalExecutorRegistry.Definition(id, stage, dependencies, Set.of(writeKind), 1,
                FrontierV3PhysicalService.INDEPENDENT, FrontierV3PhysicalExecutorRegistry.Admission.REQUIRED, tick);
    }
    private static FrontierV3PhysicalExecutorRegistry.Definition executor(String id, FrontierV3PhysicalExecutorRegistry.Stage stage,
                                                                            Set<String> dependencies, String writeKind,
                                                                            FrontierV3PhysicalExecutorRegistry.Tick tick) {
        return new FrontierV3PhysicalExecutorRegistry.Definition(id, stage, dependencies, Set.of(writeKind), 1,
                FrontierV3PhysicalService.ORDINARY, FrontierV3PhysicalExecutorRegistry.Admission.REQUIRED, tick);
    }
    private static FrontierV3PhysicalExecutorRegistry.Definition preparation(String id, FrontierV3PhysicalExecutorRegistry.Stage stage,
            Set<String> dependencies, String writeKind, FrontierV3PhysicalExecutorRegistry.Tick tick) {
        return new FrontierV3PhysicalExecutorRegistry.Definition(id, stage, dependencies, Set.of(writeKind), 1,
                FrontierV3PhysicalService.ORDINARY, FrontierV3PhysicalExecutorRegistry.Admission.DEFERABLE_PREPARATION, tick);
    }
    private static FrontierV3PhysicalExecutorRegistry.Definition responsive(String id, FrontierV3PhysicalExecutorRegistry.Stage stage,
            Set<String> dependencies, String writeKind, FrontierV3PhysicalExecutorRegistry.Tick tick) {
        return new FrontierV3PhysicalExecutorRegistry.Definition(id, stage, dependencies, Set.of(writeKind), 1,
                FrontierV3PhysicalService.RESPONSIVE, FrontierV3PhysicalExecutorRegistry.Admission.REQUIRED, tick);
    }
}
