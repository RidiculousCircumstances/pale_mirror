package io.farfrontier.palemirror.internal.frontier.v3;

import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.ZipFile;

/** Explicit equivalence proof for generation-neutral PM updates, never a world fingerprint override. */
final class FrontierV3GenerationArtifactBaseline {
    static final String PROPERTY = "pale_mirror.frontier_v3.generation_baseline_jar";
    private static final int MAX_ENTRIES = 16_384;
    private static final long MAX_BYTES = 512L * 1024 * 1024;
    private static final int MAX_ENTRY_BYTES = 32 * 1024 * 1024;
    private static final String PREFIX = "io/farfrontier/palemirror/internal/frontier/v3/";
    // Exact reviewed post-genesis execution dependencies. New versions/resources
    // require a new review; a name alone cannot hide an altered embedded library.
    private static final Map<String, String> EXECUTION_LIBRARIES = Map.ofEntries(
            Map.entry("META-INF/jarjar/config-1.4.9.jar", "47d13e3196c84f2a8ccd014ae563738c3da5b7406b38e03505ec0601a2f4fc37"),
            Map.entry("META-INF/jarjar/metadata.json", "abda9e7b0d68796e24a8b9930b9b6ca7a05b7d96151114c5e1d6d0108106c46b"),
            Map.entry("META-INF/jarjar/pekko-actor-typed_2.13-2.0.0.jar", "da6e58e4b97a90728f8b90575c3c5b7162c5bc44151f33f8b1a1ff639f383379"),
            Map.entry("META-INF/jarjar/pekko-actor_2.13-2.0.0.jar", "10c5a3f78e4879e6c647d7a4056d06816800330a66c10c6beaa6406ca76b0034"),
            Map.entry("META-INF/jarjar/pekko-slf4j_2.13-2.0.0.jar", "57c1aa9483adf44dbaf86a8bce017caf0581592865491548d2f22b6d1a9c7695"),
            Map.entry("META-INF/jarjar/scala-library-2.13.18.jar", "4e85d96ff7bc7dc627985523c3541b9917aaa08e956391380c42db21a2c4e5a0"));
    record Verified(Path path, String baselineSha256, String runtimeSha256, List<String> changedEntries) { }
    private FrontierV3GenerationArtifactBaseline() { }

    static Verified resolve(Path runtime, String configured) throws IOException {
        if (configured.isBlank()) return new Verified(runtime, "", "", List.of());
        Path baseline = Path.of(configured).toAbsolutePath().normalize();
        if (!Files.isRegularFile(runtime, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(baseline, LinkOption.NOFOLLOW_LINKS))
            throw new IllegalStateException("generation baseline requires two regular packaged PM artifacts");
        var before = entries(baseline); var after = entries(runtime);
        var names = new TreeSet<>(before.keySet()); names.addAll(after.keySet());
        var changed = new ArrayList<String>();
        for (String name : names) {
            if (Objects.equals(before.get(name), after.get(name))) continue;
            if ((name.equals("io/farfrontier/palemirror/frontier/v3/model/navigation/KnownLocalAccess$Frontier.class")
                    || name.equals(PREFIX + "FrontierV3ScheduledPreparation$5.class"))
                    && before.containsKey(name) && !after.containsKey(name)) {
                // Retired frontier/future carriers: deletion only, never authorize a new companion.
            } else if (EXECUTION_LIBRARIES.containsKey(name)) {
                if (!Objects.equals(after.get(name), EXECUTION_LIBRARIES.get(name))
                        || before.containsKey(name) && !Objects.equals(before.get(name), EXECUTION_LIBRARIES.get(name)))
                    throw new IllegalStateException("unreviewed execution dependency bytes: " + name);
            } else if (!neutral(name)) throw new IllegalStateException("generation baseline differs outside neutral adapters: " + name);
            changed.add(name);
        }
        return new Verified(baseline, sha256(baseline), sha256(runtime), List.copyOf(changed));
    }

    private static boolean neutral(String name) {
        // Local optional parking retains rejected native candidates; no genesis/format consumer.
        if(name.equals(PREFIX+"FrontierV3ClearanceProbe.class") || name.equals(PREFIX+"FrontierV3ClearanceProbe$Pending.class"))return true;
        // Volatile post-genesis native graph/checkpoint continuations. No new retained
        // grammar, producer, generation input or physical write authority is admitted.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/process/CombatManeuverPreparation$Disposition.class")
                || List.of("FrontierV3NativePathPreparationGameTests.class",
                    "FrontierV3NativePathSearch.class", "FrontierV3NativePathSearch$Graph.class",
                    "FrontierV3NativePathPreparations.class", "FrontierV3NativePathPreparations$Key.class",
                    "FrontierV3NativePathPreparations$Task.class", "FrontierV3NativePathPreparations$Turn.class",
                    "FrontierV3NativePathPreparations$Purpose.class",
                    "FrontierV3NativePathPreparations$1.class", "FrontierV3GoalNavigation$NativePreparationMode.class",
                    "FrontierV3GoalNavigation$ProviderPermission.class", "FrontierV3GameTestSlice.class",
                    "FrontierV3MinecraftGoalNavigation$Preparation.class",
                    // Same javap -p -c instruction listings against deployed e993;
                    // only source offsets move around the new private continuation.
                    "FrontierV3MinecraftGoalNavigation$Control.class", "FrontierV3MinecraftGoalNavigation$CrossingWait.class",
                    "FrontierV3MinecraftGoalNavigation$Demand.class", "FrontierV3MinecraftGoalNavigation$Failure.class",
                    "FrontierV3MinecraftGoalNavigation$FollowingWait.class", "FrontierV3MinecraftGoalNavigation$Observation.class")
                    .stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Owned post-genesis maneuver/optional-placement preparation only. The additive
        // maneuver_prepared codec is command ingress; reduction retains existing events.
        // Existing event/codec layouts are unchanged. Value companions were checked with
        // javap -p -c against deployed0800 (18 identical instruction listings).
        // No wildcard, generator, bootstrap, recipe or snapshot schema authorization.
        if (List.of(
                "io/farfrontier/palemirror/frontier/v3/model/AmbientPlacementPolicy$Preparation.class",
                "io/farfrontier/palemirror/frontier/v3/model/ServiceAccessCoordinator$AccessDecision.class",
                "io/farfrontier/palemirror/frontier/v3/model/ServiceAccessCoordinator$AccessReason.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatEvent$Completed.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatEvent$ManeuverClosed.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatEvent$ManeuverLaunched.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatEvent$ManeuverPrepared.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatEvent$ManeuverRequested.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatEvent$ManeuverSelected.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatEvent$PositionBlocked.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatEvent$PositionPlanned.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatEvent$Prepared.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatEvent$StanceObserved.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatEvent$WeaponDefined.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatEvent$WeaponObserved.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatEvent.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/CombatTransitions.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/MeleeManeuvers$Candidates.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/MeleeManeuvers.class",
                "io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianInteractionStations$Search.class",
                "io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianInteractionStations.class",
                "io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianPreparationWaitIndex$Key.class",
                "io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianPreparationWaitIndex$Wait.class",
                "io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianPreparationWaitIndex.class",
                "io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianRoutePlanning$CachedDirectPlanner$RegionalQuery.class",
                "io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianRoutePlanning$CachedDirectPlanner.class",
                "io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianRoutePlanning$Endpoints.class",
                "io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianRoutePlanning$Observation.class",
                "io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianRoutePlanning$Prepared.class",
                "io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianRoutePlanning$Remembering.class",
                "io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianRoutePlanning.class",
                "io/farfrontier/palemirror/frontier/v3/persistence/CombatPayloadCodecs$1.class",
                "io/farfrontier/palemirror/frontier/v3/persistence/CombatPayloadCodecs.class",
                "io/farfrontier/palemirror/frontier/v3/process/CombatManeuverPreparation$Result.class",
                "io/farfrontier/palemirror/frontier/v3/process/CombatManeuverPreparation$Search.class",
                "io/farfrontier/palemirror/frontier/v3/process/CombatManeuverPreparation.class",
                "io/farfrontier/palemirror/frontier/v3/process/CombatManeuverProcess.class",
                "io/farfrontier/palemirror/internal/frontier/v3/FrontierV3AmbientPlacementPreparations$Task.class",
                "io/farfrontier/palemirror/internal/frontier/v3/FrontierV3AmbientPlacementPreparations.class",
                "io/farfrontier/palemirror/internal/frontier/v3/FrontierV3CombatManeuverPreparations$Task.class",
                "io/farfrontier/palemirror/internal/frontier/v3/FrontierV3CombatManeuverPreparations.class",
                "io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PedestrianPlanning.class",
                "io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ScheduledPreparation$5.class",
                "io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ServicePointClearance$Advice.class",
                "io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ServicePointClearance$Preparation.class",
                "io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ServicePointClearance.class")
                .contains(name)) return true;
        // Native body admission only: carries an existing owner's ephemeral route.
        // No genesis, terrain-generation, rules or codec caller; exact companion only.
        if (List.of("FrontierV3BodyPlacement.class", "FrontierV3BodyPlacement$Permission.class",
                "FrontierV3ActorBodyController$BirthRequest.class", "FrontierV3SceneExecutor.class",
                // Verified javap -p -c identical value companions; source offsets only.
                "FrontierV3BodyPlacement$Rejection.class", "FrontierV3BodyPlacement$Selection.class")
                .stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Personal-use admission uses the existing owner-declared cargo exclusion.
        // No recipe, inventory/claim codec, genesis or work-retirement rule changes.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/model/ActorConsumables.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/model/ActorConsumableUse.class")) return true;
        // Post-start native service scheduling only; exact owner/effect checks,
        // per-stage bounds, generation inputs and canonical codecs are unchanged.
        if (List.of("FrontierV3PhysicalService.class", "FrontierV3PhysicalLanes.class", "FrontierV3PhysicalExecutors.class",
                "FrontierV3PhysicalExecutorRegistry.class", "FrontierV3PhysicalExecutorRegistry$Definition.class",
                "FrontierV3PhysicalExecutorRegistry$Diagnostic.class", "FrontierV3PhysicalExecutorRegistry$Turn.class",
                "FrontierV3SceneBehaviorRegistry.class").stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Post-start ready callbacks only: fair admission of the existing clock
        // and physical producers. No genesis caller, schedule, rule or codec.
        if (name.equals(PREFIX + "FrontierV3CanonicalResumption.class")
                || name.equals(PREFIX + "FrontierV3ServerLifecycle.class")) return true;
        // Exact post-genesis receipt/notification owners. These changes add no
        // wire fields, bootstrap data or generation consumer.
        if (List.of("FrontierV3ResponsiveWork.class", "FrontierV3ConfirmedNativeEvent.class",
                "FrontierV3OperationLedger.class").stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        if (name.equals("io/farfrontier/palemirror/frontier/v3/model/security/SecurityReview.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/process/CombatProcessModule.class")) return true;
        // Lazy native placement and detached return-endpoint advice only; no
        // field transition, harvest amount, payload or bootstrap change.
        if (List.of("FrontierV3FieldEquipmentExecutor.class", "FrontierV3FieldEquipmentExecutor$ReturnSelection.class")
                .stream().anyMatch(owner -> name.equals(PREFIX + owner))
                || name.equals("io/farfrontier/palemirror/frontier/v3/model/FieldEquipment.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/model/FieldEquipment$ReturnBasis.class")) return true;
        // Post-genesis disposable melee recommendations and registered approach
        // permission only. No combat reducer, recipe, generation or codec changed.
        if (List.of("model/GuardCombatCapability.class", "model/combat/CombatCapability.class",
                "model/combat/MeleeDecisionAdvice.class", "model/combat/MeleeDecisionAdvice$Invalidation.class", "model/combat/MeleeDecisionAdvice$StanceChange.class", "model/combat/MeleeDecisionAdvice$Recommendation.class",
                "model/combat/MeleeApproach.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/" + owner))) return true;
        if (List.of("FrontierV3PekkoRuntime$Realtime.class", "FrontierV3CombatDecisions.class", "FrontierV3CombatDecisions$Submit.class",
                "FrontierV3CombatExecutor.class", "FrontierV3CombatExecutor$DecisionEpoch.class",
                // Unchanged immutable motion carrier; enclosing source offsets moved.
                "FrontierV3CombatExecutor$ObservedMotion.class", "FrontierV3MeleeGuidance.class")
                .stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Runtime-only positive guard positioning. Initial schedules, guard
        // staffing/equipment, combat reducers and canonical codecs are unchanged.
        if (List.of("process/GuardProgressAdvice.class", "process/GuardProgressAdvice$1.class", "process/GuardProgressAdvice$1$1.class",
                "process/GuardPatrolProcess.class", "process/GuardPatrolProcess$Inputs.class", "model/combat/MeleePositions.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/" + owner))) return true;
        // Read-only settlement readiness applies the same current-execution gate.
        if (name.equals(PREFIX + "FrontierV3SettlementDiagnostic.class")) return true;
        // Post-genesis standing now consumes the existing actor's declared dimensions.
        // No bootstrap, rules, layout, codec or body/cargo authority changes. The
        // four value companions have identical javap -p -c instructions/signatures;
        // their enclosing source line tables moved with the provider signature.
        if (List.of("FrontierV3AmbientMovementExecutor.class", "FrontierV3HiveReturnMotion.class",
                "FrontierV3SceneReadiness.class", "FrontierV3SceneBehaviorRegistry$StandingPositionProvider.class",
                "FrontierV3SceneBehaviorRegistry$Behavior.class", "FrontierV3SceneBehaviorRegistry$ReleaseFailurePolicy.class",
                "FrontierV3SceneExecutor$Body.class", "FrontierV3SceneExecutor$LeaseMember.class")
                .stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Harm ingress classifies a retained armed appointment by its current
        // execution before requesting safety. No bootstrap, descriptor, event
        // shape, codec, rules or initial schedule changes accompany this review.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/process/SecurityProcessModule.class")) return true;
        // Post-incident safety advice only. These ephemeral previews/choices
        // never enter genesis or a codec. The existing catalog entry changes
        // runtime preparation; module registration and initial schedules stay
        // unchanged. No body, resource or execution authority moves to a worker.
        if (List.of("process/EvasionProcess$ReviewPrefix.class", "process/EvasionProcess$TargetRequest.class",
                "process/EvasionReviewAdvice.class", "process/EvasionReviewAdvice$1.class",
                "process/EvasionReviewAdvice$1$1.class", "process/EvasionReviewAdvice$1$1$1.class",
                "process/EvasionReviewAdvice$Search.class", "process/EvasionReviewAdvice$Target.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/" + owner))) return true;
        // Post-genesis resumable cultivation/economic advice. Genesis still
        // calls the original ReachableSurfaceArea.select: its instructions and
        // those of the constructor are unchanged; only NestMembers gains Search.
        // Search has no genesis caller. Rules, layouts and codecs are identical.
        if (List.of("model/CultivationEconomicEvaluation.class", "model/CultivationEconomicEvaluation$LandInput.class",
                "model/CultivationEconomicEvaluation$Preparation.class", "model/CultivationPlanning$LandInput.class",
                "model/FieldDevelopmentLand$Preparation.class", "model/FieldDevelopmentLand$Discovery.class",
                "model/geometry/ReachableSurfaceArea.class", "model/geometry/ReachableSurfaceArea$Search.class",
                "process/SettlementEconomicPlanPreparation.class", "process/SettlementEconomicPlanPreparation$Preparation.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/" + owner))) return true;
        // Completed service geometry only: regional dependency policy and values
        // are unchanged; pure calculation no longer owns a shared directory lock.
        if (List.of("ServicePointGeometryCache.class", "StorageServiceBoundaries.class",
                "ProductionServiceBoundaries.class", "ExtractionServiceBoundaries.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/model/" + owner))) return true;
        // Current no-demand forestry publication and preservation of the existing
        // Ready capability through registry/context wrappers. Genesis clocks,
        // forestry progress instructions and codecs remain unchanged.
        if (List.of("ForestryWorkProcess.class", "ForestryWorkProcess$2.class",
                // javap-identical former $2 enum switch table, compiler-renumbered.
                "ForestryWorkProcess$3.class", "ScheduledReviewAdmission.class", "ScheduledReviewAdmission$1.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/process/" + owner))) return true;
        // Active scout route preparation only. The existing search, clock and
        // reducers keep their policy; the new bounded memo carries positive geometry.
        if (List.of("model/HiveGroundNavigation.class", "model/HiveGroundNavigation$ScoutRouteKey.class",
                "model/HiveGroundNavigation$ScoutRouteChoice.class", "model/HiveGroundNavigation$ScoutRouteStatistics.class", "process/HiveScoutPatrolProcess.class",
                "process/HiveScoutPatrolProcess$1.class", "process/HiveScoutPatrolProcess$1$1.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/" + owner))) return true;
        // Exact worker/conditional-planning consumers only. Factory bootstrap,
        // initial schedules and all canonical codecs remain byte-identical.
        if (List.of(
                "kernel/InMemoryFrontierEngine.class",
                "kernel/InMemoryFrontierEngine$PendingAdvice.class",
                // Unchanged signatures/instructions; enclosing source offsets moved.
                "kernel/InMemoryFrontierEngine$PendingCalculation.class",
                "kernel/InMemoryFrontierEngine$PreparedCommit.class",
                "kernel/ScheduledActionQueue.class",
                "kernel/ScheduledActionQueue$Mutation.class",
                "kernel/ScheduleExecutionIndex.class",
                "kernel/ScheduleExecutionIndex$CalculationWait.class",
                "kernel/ScheduledActionPlanner.class",
                "kernel/ScheduledActionPlanner$1.class",
                "kernel/ScheduledDispatchTurn.class",
                // Volatile admission metadata only; no codecs or genesis inputs.
                "kernel/ScheduledAdviceService.class",
                "kernel/ScheduledAdvisory.class",
                "kernel/ScheduledAdvisory$1.class",
                "kernel/ScheduledAdvisory$2.class",
                "kernel/ScheduledAdvisory$Completion.class",
                "kernel/ScheduledExecutionOwner.class",
                "kernel/ScheduledExecutionOwner$Kind.class",
                "process/GoodsParticipantOpportunityAdvice.class",
                "process/GoodsParticipantOpportunityAdvice$1.class",
                "process/GoodsParticipantOpportunityAdvice$1$1.class",
                "process/GoodsOpportunityInputs.class",
                "process/ResourceHaulingPolicy.class",
                "process/ResourceHaulingPolicy$RequestKey.class",
                "model/LandUseExclusions.class",
                "process/GoodsParticipantReviewAdvice.class",
                "process/GoodsParticipantReviewAdvice$1.class",
                "process/GoodsParticipantReviewAdvice$1$1.class",
                "process/PedestrianPlanningContinuations.class",
                "process/ScheduledPlanningPreparation.class",
                "runtime/FrontierWorldConfigurationFactory$1.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/" + owner))) return true;
        // Independent positive meal preparation and current publication only.
        // No genesis recipe/layout/codec changes. Catalog/factory outer classes
        // and the listed unmodified companions retain their C9 instructions;
        // catalog initial schedules and their lambdas remain equivalent while
        // runtime activity/cultivation advice wiring changes. Catalog$5 adds only
        // the activity advice port. No unknown companion is admitted.
        if (List.of("kernel/ScheduledPreparation.class", "kernel/ScheduledPreparation$Ready.class",
                "model/ResidentActivityCoordinator.class", "model/ResidentDiningPlaces.class",
                "model/ResidentMealOpportunity.class", "model/ResidentMealOpportunity$Search.class",
                "process/ResidentMealSelectionAdvice.class", "process/ScheduledPlanningPreparation$1.class",
                "process/ResidentServiceExitAdvice.class", "process/ResidentServiceExitAdvice$1.class", "process/ResidentServiceExitAdvice$Target.class",
                "process/PedestrianPlanningContinuations$1SliceReads.class",
                "model/navigation/PedestrianOpportunitySearch.class", "model/navigation/PedestrianOpportunitySearch$Slice.class",
                "model/navigation/PedestrianOpportunitySearch$Status.class",
                "process/PedestrianPlanningContinuations$1.class",
                "process/FrontierWorldProcessCatalog.class", "process/FrontierWorldProcessCatalog$5.class",
                "process/FrontierWorldProcessCatalog$6.class", "process/FrontierWorldProcessCatalog$7.class",
                "process/FrontierWorldProcessCatalog$8.class", "process/FrontierWorldProcessCatalog$9.class",
                "process/FrontierWorldProcessCatalog$10.class", "process/FrontierWorldProcessCatalog$11.class",
                "process/FrontierWorldProcessCatalog$12.class",
                "runtime/FrontierWorldConfigurationFactory.class", "runtime/FrontierWorldConfigurationFactory$2.class",
                "runtime/FrontierWorldConfigurationFactory$1$1.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/" + owner))) return true;
        // Post-genesis conditional land selection/current admission. Rules,
        // codecs and bootstrap are unchanged; module/catalog initial scheduling
        // instructions and lambda bodies match C9. Recorder instructions are
        // identical; only its enclosing source offsets moved.
        if (List.of("model/CultivationPlanning.class", "model/CultivationPlanning$CropPlan.class", "model/CultivationPlanning$CropSelection.class",
                "model/CultivationPlanning$CropTurn.class", "model/CultivationPlanning$Inputs.class",
                "model/CultivationPlanning$Preparation.class", "model/CultivationPlanning$Prepared.class",
                "model/CultivationPlanning$Refusal.class", "model/CultivationPlanning$Revalidation.class",
                "model/CultivationPlanning$SelectedCrop.class", "model/FieldDevelopmentLand.class",
                "model/FieldDevelopmentLand$Survey.class", "model/FieldLandAdmission.class",
                "model/FieldLandAdmission$Result.class", "model/FieldLandAdmission$DeclarationCapacity.class",
                "model/geometry/KnownBlockReadWitness.class", "model/geometry/KnownBlockReadWitness$Recorder.class",
                "process/CultivationProcessModule.class", "process/CultivationProcessModule$1.class",
                "process/CultivationProcessModule$1$1.class", "process/CultivationProcessModule$1$1$1.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/" + owner))) return true;
        // Runtime native-site selection only. Genesis's canAppend predicate
        // retains its instructions; no recipe, survey, codec or initial site changes.
        if (List.of("model/NativeExtractionAdmission.class", "model/NativeExtractionAdmission$1.class",
                "model/NativeExtractionAdmission$Selection.class",
                "model/NativeExtractionAdmission$Request.class", "model/NativeExtractionAdmission$Inputs.class",
                "model/NativeExtractionAdmission$Preparation.class", "model/NativeExtractionAdmission$Prepared.class",
                "process/ExtractionWorkProcess.class", "process/ExtractionWorkProcess$1.class",
                "process/NativeExtractionReviewAdvice.class",
                "process/NativeExtractionReviewAdvice$1.class", "process/NativeExtractionReviewAdvice$1$1.class",
                "process/NativeExtractionReviewAdvice$1$1$1.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/" + owner))) return true;
        if (List.of(
                "FrontierV3PekkoRuntime.class",
                // javap-reviewed enum switch table; no semantic/generation state.
                "FrontierV3PekkoRuntime$1.class",
                "FrontierV3RangedDiagnostic.class",
                "FrontierV3PekkoRuntime$Address.class",
                "FrontierV3PekkoRuntime$Auxiliary.class",
                "FrontierV3PekkoRuntime$Critical.class",
                "FrontierV3PekkoRuntime$Dispatch.class",
                "FrontierV3PekkoRuntime$Owner.class",
                "FrontierV3PekkoRuntime$Work.class",
                "FrontierV3ScheduledPreparation.class",
                "FrontierV3ScheduledPreparation$1.class",
                "FrontierV3ScheduledPreparation$2.class",
                "FrontierV3ScheduledPreparation$3.class",
                "FrontierV3ScheduledPreparation$4.class")
                .stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Read-only post-genesis JFR context/CPU evidence. State has identical
        // javap instructions/signatures; only enclosing source line offsets moved.
        if (List.of("FrontierV3DelayTrace.class", "FrontierV3DelayTrace$Task.class",
                "FrontierV3DelayTrace$Point.class", "FrontierV3DelayTrace$State.class")
                .stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Post-genesis access arbitration only; WAITING is an ephemeral owner
        // declaration, never a persisted tag or a genesis/layout input.
        if (List.of("ResidentMealServiceAccess.class", "ServiceAccessCoordinator.class", "ServiceAccessDemand$Presence.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/model/" + owner))) return true;
        // Existing post-genesis food effect now admits the shared inventory fence
        // before submitting its preparation, including a seated actor's pending healing.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/model/ResidentMealPhysicalAuthority.class")
                || name.equals(PREFIX + "FrontierV3ResidentMealPhysicalEffect.class")) return true;
        // Post-genesis scheduling hints for a loaded service point or a naturally
        // departing store. Neither changes the observation/projection protocol.
        if (List.of("FrontierV3ContainerServiceWindow.class", "FrontierV3ReferenceContainerCustodyExecutor.class",
                "FrontierV3TerrainDeparture.class",
                // Value companion's signatures and instructions are unchanged.
                "FrontierV3ReferenceContainerCustodyExecutor$Observed.class")
                .stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Runtime optional walking search only: resume its bounded frontier after
        // slice exhaustion. No bootstrap, terrain capture, layout or codec changes.
        if (List.of("KnownLocalAccess.class", "KnownLocalAccess$Query.class", "KnownLocalAccess$Opportunity.class", "LocalOpportunitySearch.class",
                "LocalOpportunitySearch$Frontier.class", "LocalOpportunitySearch$Slice.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/model/navigation/" + owner))) return true;
        // Only pending runtime reservations use the held-allocation branch;
        // genesis has no slot claims and retains the identical ordinary projection.
        if (List.of("FungibleContainerLayout.class", "ReferenceContainerCustody.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/model/" + owner))) return true;
        // Runtime contact refinement/placement only. These exact owners have no
        // genesis, survey, recipe or initial bootstrap consumer.
        if (List.of("AmbientPlacementPolicy.class", "ResidentMealGrounded.class",
                "navigation/PedestrianVerticalSettlement.class", "navigation/ActorMovementGrounded.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/model/" + owner))) return true;
        // Live native final-leg centering consumes the retained body profile;
        // neither owner is called by genesis, terrain survey or recipes.
        if (List.of("FrontierV3NativeStationAlignment.class", "FrontierV3MinecraftGoalNavigation.class")
                .stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Post-genesis field-effect recovery and safe activity handoff only.
        // The diagnostic producer adds a stable unused tag; no genesis/recipe/terrain input changes.
        if (List.of("HarvestActivityCapability.class", "ResourceSiteDiagnosticProducer.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/model/" + owner))) return true;
        // Existing selected maneuver warning resumes on the responsive owner;
        // only runtime continuation/delivery changes, with no new durable payload.
        if (name.equals(PREFIX + "FrontierV3CombatManeuvers.class")) return true;
        // COLD field continuation prepares a discardable equipment-return choice.
        // Only the runtime planning overload changed; genesis, schemas and field layouts do not.
        if (List.of("ResourceSiteHarvestPlanning.class", "HarvestEquipmentReturnAdvice.class", "HarvestEquipmentReturnAdvice$Choice.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/process/" + owner))) return true;
        // Existing switch companion is javap-identical; only line metadata moved.
        if (List.of("AmbientActorProcess.class", "ResourceSiteProcess.class", "ResourceSiteProcess$1.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/process/" + owner))) return true;
        // Post-genesis scout handoff moves source offsets only in this exact value companion.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/process/AmbientActorProcess$AmbientGoal.class")) return true;
        if (List.of("FrontierV3DiagnosticJson.class", "FrontierV3HarvestDiagnosticJson.class",
                "FrontierV3ResourceFieldGrowthProjector.class", "FrontierV3ResourceFieldGrowthProjector$Result.class",
                "FrontierV3ResourceFieldWorkExecutor.class", "FrontierV3ResourceFieldWorkExecutor$1.class",
                "FrontierV3ResourceFieldObservationGameTests.class")
                .stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        if (name.equals("META-INF/pale-mirror-runtime-identity.properties")) return true;
        // Only post-genesis COLD harvest refusals use this diagnostic field.
        // Its wire framing and all other payload codecs remain unchanged.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/persistence/ResourceSitePayloadCodecs.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/persistence/ResourceSitePayloadCodecs$8.class")) return true;
        // Post-genesis native sample admission publishes required durability
        // continuations before entering an optional random-update allowance.
        if (name.equals(PREFIX + "FrontierV3ServerRuntime.class")
                || name.equals(PREFIX + "FrontierV3EnvironmentalAdmission.class")
                || name.equals(PREFIX + "FrontierV3TerrainAdmissionGameTests.class")) return true;
        // Unchanged fixture companion, verified with javap -p -c; only line metadata moved.
        if (name.equals(PREFIX + "FrontierV3TerrainAdmissionGameTests$1Producer.class")) return true;
        // Native unload observation and exact retained seat-return recognition;
        // these owners cannot run until a physical body exists after genesis.
        if (List.of("FrontierV3ActorBodyController.class", "FrontierV3BodyObservation.class",
                "FrontierV3BodyObservationSave.class", "FrontierV3SeatContactGameTests.class",
                "mixin/FrontierV3EntityDepartureMixin.class").stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Exact unchanged companions: javap -p -c is identical to the prior artifact.
        if (List.of("FrontierV3ActorBodyController$Admission.class",
                "FrontierV3ActorBodyController$JoinedResidence.class", "FrontierV3ActorBodyController$Result.class",
                "FrontierV3BodyObservation$DepartingContact.class", "FrontierV3BodyObservation$Observation.class",
                "FrontierV3BodyObservationSave$LoadedPose.class").stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Post-genesis body presentation demand; no generation or terrain writer.
        // Exact companions have identical javap -p -c output; only source metadata moved.
        if (List.of("FrontierV3AmbientActorExecutor.class", "FrontierV3AmbientActorExecutor$JoinDisposition.class",
                "FrontierV3AmbientActorExecutor$1.class",
                "FrontierV3AmbientActorExecutor$ObservedPosition.class", "FrontierV3AmbientActorExecutor$Result.class",
                "FrontierV3AmbientActorExecutor$SceneCarrierFenceResult.class")
                .stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Change-only scope-admission diagnostics after native insertion; no genesis caller.
        if (name.equals(PREFIX + "FrontierV3AmbientHotAdmission.class")) return true;
        // Runtime source admission/effect safety only; genesis does not cut blocks.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/model/ExtractionWorkSafety.class")) return true;
        // Post-genesis service egress now binds candidate geometry to its declared actor.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/model/KnownServiceExitNavigation.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/model/ResourceAccessClearance.class")
                || name.equals(PREFIX + "FrontierV3ServiceClearanceNavigation.class")) return true;
        // Native fixtures reserve their actual arenas instead of a one-cell template.
        if (List.of("FrontierV3LocalNavigationGameTests.class", "FrontierV3NavigationShapeGameTests.class",
                "FrontierV3BodyObservationGameTests.class").stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Reviewed current-contact departure only. Genesis connectivity still calls
        // the unchanged knowledge/forJourney/passages methods; forField and the
        // new departure capability are post-genesis work/interruption consumers.
        if (List.of("KnownPedestrianRouteKnowledge.class", "KnownPedestrianRouteKnowledge$FieldScope.class",
                "KnownPedestrianRouteKnowledge$FieldView.class", "PedestrianLocalDeparture.class",
                "ResourceSiteHarvestKnownNavigation.class", "ResourceStorageNavigation.class",
                "ShipmentEndpointComposition.class", "ShipmentEndpointPort.class", "StorageShipmentEndpointPort.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/model/" + owner))) return true;
        // Pure interaction-candidate memo; existing companions differ only in debug line metadata.
        // No terrain generation, knowledge facts, permissions or routing results change.
        if (List.of("KnownPedestrianRouteKnowledge$InteractionQuery.class", "KnownPedestrianRouteKnowledge$1.class",
                "KnownPedestrianRouteKnowledge$LocalRoutes.class",
                // Reviewed javap instruction-equivalent companions; source offsets only.
                "KnownPedestrianRouteKnowledge$JourneyKey.class", "KnownPedestrianRouteKnowledge$Passage.class",
                "KnownPedestrianRouteKnowledge$Passage$Reach.class", "KnownPedestrianRouteKnowledge$SettlementPassage.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/model/" + owner))) return true;
        // This owner runs only after genesis. Its courtesy destination choice
        // neither generates terrain nor changes bootstrap/ruleset/codec inputs.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/process/ResidentServiceTurnover.class")) return true;
        if (name.equals("io/farfrontier/palemirror/frontier/v3/process/ResidentMealProcess.class")) return true;
        // Exact javac enum-switch helper; source-line metadata follows its owner.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/process/ResidentMealProcess$1.class")) return true;
        if (name.equals("io/farfrontier/palemirror/frontier/v3/model/SeatAccessClearance.class")) return true;
        // Post-genesis field admission recovery; Candidate differs only in debug-line metadata.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/model/FrontierResourceSiteHarvestSceneSupport.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/model/FrontierResourceSiteHarvestSceneSupport$Candidate.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/model/ResourceSiteHarvestScenePreparationAborted.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/process/FrontierResourceSiteProcessModule.class")) return true;
        // Runtime safety uses dated victim support, not a stale HOT canonical
        // checkpoint. New v2 perception and legacy replay codecs only; unchanged
        // snapshot layout, genesis, rules, recipes and body authority.
        if (List.of("model/SafetyActivityCapability.class", "model/combat/Evasion.class",
                "model/combat/EvasionEvent.class", "model/combat/EvasionEvent$Perceived.class",
                // Existing value companions retain instructions; only source offsets moved.
                "model/combat/EvasionEvent$Started.class", "model/combat/EvasionEvent$Destination.class", "model/combat/EvasionEvent$Ended.class",
                "model/combat/EvasionTransitions.class", "model/DiagnosticProducerContract.class",
                "persistence/EvasionPayloadCodecs.class", "persistence/EvasionPayloadCodecs$1.class",
                "process/EvasionProcess.class", "process/EvasionProcessModule.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/" + owner))) return true;
        if (name.equals(PREFIX + "FrontierV3EvasionObserver.class")) return true;
        // Existing bounded combat recorder: read-only canonical safety/movement facts.
        if (name.equals(PREFIX + "FrontierV3CombatTrace.class")) return true;
        // Outward service permissions are a post-genesis movement constraint.
        // Only these reviewed owners may differ; no generator or nested wildcard.
        if (List.of("model/OutwardServiceGeometry.class", "model/OutwardServiceGeometry$Version.class",
                "process/ServiceExitMovementProvider.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/" + owner))) return true;
        if (name.equals("io/farfrontier/palemirror/frontier/v3/model/ServiceClearanceRoutes.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/model/ServiceAreaDestinations.class")) return true;
        // Current source collision only: bootstrap ground never calls this observation overlay.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/model/RetainedNavigationGeometry.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/model/RetainedNavigationGeometry$1.class")) return true;
        // Shared post-genesis development permission only. Native genesis does not call this owner.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/model/LandUseExclusions.class")) return true;
        // Only the live-body route actuator calls this owner, after genesis.
        // Its local-search refinement cannot change terrain, surveys or admission.
        if (List.of("FrontierV3RouteNavigation.class", "FrontierV3RouteNavigation$Leg.class",
                "FrontierV3RouteNavigation$Retry.class", "FrontierV3RouteNavigation$Planned.class")
                .stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Scheduler wake addresses and derived egress only; no genesis caller.
        if (name.equals("io/farfrontier/palemirror/frontier/v3/model/ServiceBoundaryComposition.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/model/ServiceClearanceTargets.class")
                // Reviewed javap-identical value companion; only source-line metadata moved.
                || name.equals("io/farfrontier/palemirror/frontier/v3/model/ServiceClearanceTargets$Selection.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/model/ResidentMealKnownNavigation.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/process/ResidentActivityProcess.class")
                // Exact scheduler companions with unchanged instructions; source lines moved.
                || name.equals("io/farfrontier/palemirror/frontier/v3/process/ResidentActivityProcess$1.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/process/ResidentActivityProcess$AdmissionImage.class")
                || name.equals("io/farfrontier/palemirror/frontier/v3/process/ResidentActivityProcess$CachedAdmission.class")) return true;
        // Post-genesis meal reservation and its one additive population event.
        // Existing snapshot, payload and physical lifecycle formats are unchanged.
        if (List.of("model/ResidentMeal.class", "model/ResidentMealColdSeatReselected.class",
                "model/ResidentMealSeating.class", "persistence/FrontierSnapshotDescriptorInventory.class",
                "persistence/FrontierWorldPayloadCodecs.class", "persistence/ResidentMealColdSeatReselectionCodec.class",
                "process/FrontierPopulationProcessModule.class")
                .stream().anyMatch(owner -> name.equals("io/farfrontier/palemirror/frontier/v3/" + owner))) return true;
        // Post-genesis pedestrian clearance and its exact current-command dependencies.
        // These owners do not generate or survey terrain; unknown nested producers stay fenced.
        if (List.of("FrontierV3CourtesyPassage.class", "FrontierV3CourtesyPassage$Claim.class",
                "FrontierV3PedestrianTraffic.class", "FrontierV3PedestrianTraffic$1.class",
                "FrontierV3PedestrianYieldRequests.class", "FrontierV3PedestrianYieldRequests$Blocker.class",
                "FrontierV3PedestrianYieldRequests$Link.class", "FrontierV3PedestrianYieldRequests$Request.class",
                "FrontierV3ResidentMealNavigation.class", "FrontierV3RouteNavigationGameTests$CourtesyFixtureStore.class")
                .stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        // Exact live navigation owners and javac line/switch companions. Do not
        // admit a wildcard: a new nested producer needs its own equivalence review.
        if (List.of("FrontierV3GoalNavigation.class", "FrontierV3GoalNavigation$1.class",
                "FrontierV3GoalNavigation$BlockReason.class", "FrontierV3GoalNavigation$CapturedPermission.class",
                "FrontierV3GoalNavigation$Goal.class", "FrontierV3GoalNavigation$Result.class",
                "FrontierV3GoalNavigation$Status.class", "FrontierV3GoalNavigation$UnmodeledPermission.class",
                "FrontierV3ServiceApproachNavigation.class", "FrontierV3ServiceApproachNavigation$WaitingDirective.class",
                // Current physical admission only; no bootstrap/catalogue caller.
                "FrontierV3StandingPosition.class", "FrontierV3BodyPlacementGameTests.class",
                "FrontierV3RouteNavigationGameTests.class")
                .stream().anyMatch(owner -> name.equals(PREFIX + owner))) return true;
        if (!name.startsWith(PREFIX) || !name.endsWith(".class")) return false;
        String relative = name.substring(PREFIX.length());
        // These are observer tooling or post-genesis work scheduling. Generator,
        // world-load owners, mixins, bootstrap, dependencies and resources remain exact.
        if (relative.startsWith("client/")) return true;
        for (String owner : List.of("FrontierV3PendingProjection", "FrontierV3WorksiteProjection",
                "FrontierV3TerrainSearchCommands", "FrontierV3GenerationArtifactBaseline", "FrontierV3HotHandoffDiagnostic",
                "FrontierV3ResidentMealDepartureRecovery", "FrontierV3MinecraftOperation", "FrontierV3OperationConfirmation",
                "FrontierV3HarvestSceneStandingAdmission", "FrontierV3ResourceSiteHarvestSceneExecutor", "FrontierV3PedestrianCourtesy",
                "FrontierV3ForestryWorksiteOwner", "FrontierV3ExtractionWorksiteOwner", "FrontierV3ExtractionDiagnosticJson")) {
            if (relative.equals(owner + ".class") || relative.startsWith(owner + "$")) return true;
        }
        return false;
    }

    private static Map<String, String> entries(Path artifact) throws IOException {
        var result = new TreeMap<String, String>(); long total = 0;
        if (Files.size(artifact) > MAX_BYTES) throw new IllegalStateException("generation baseline artifact exceeds bound");
        try (var zip = new ZipFile(artifact.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement(); if (entry.isDirectory()) continue;
                if (result.size() >= MAX_ENTRIES) throw new IllegalStateException("generation baseline entry count exceeds bound");
                byte[] content;
                try (var input = zip.getInputStream(entry)) { content = input.readNBytes(MAX_ENTRY_BYTES + 1); }
                total += content.length;
                if (content.length > MAX_ENTRY_BYTES || total > MAX_BYTES)
                    throw new IllegalStateException("generation baseline contents exceed bound");
                String hash = HexFormat.of().formatHex(digest().digest(content));
                if (result.putIfAbsent(entry.getName(), hash) != null)
                    throw new IllegalStateException("duplicate generation baseline entry: " + entry.getName());
            }
        }
        return result;
    }

    private static String sha256(Path path) throws IOException {
        var digest = digest();
        try (var input = Files.newInputStream(path)) {
            byte[] buffer = new byte[65_536]; int read;
            while ((read = input.read(buffer)) >= 0) digest.update(buffer, 0, read);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable", impossible); }
    }
}
