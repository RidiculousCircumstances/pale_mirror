package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3GenerationArtifactBaselineTest {
    @Test void profiledStandingReviewDoesNotAdmitOtherMotionOrProviderCompanions() throws Exception {
        var empty=jar("profiled-standing-empty.jar",Map.of());
        for(var name:List.of("FrontierV3AmbientMovementExecutor", "FrontierV3HiveReturnMotion",
                "FrontierV3SceneReadiness", "FrontierV3SceneBehaviorRegistry$StandingPositionProvider",
                "FrontierV3SceneBehaviorRegistry$Behavior", "FrontierV3SceneBehaviorRegistry$ReleaseFailurePolicy",
                "FrontierV3SceneExecutor$Body", "FrontierV3SceneExecutor$LeaseMember")) {
            var entry=ROOT+name+".class";
            assertEquals(List.of(entry),FrontierV3GenerationArtifactBaseline.resolve(
                    jar("profiled-standing-reviewed.jar",Map.of(entry,"reviewed")),empty.toString()).changedEntries());
            assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                    jar("profiled-standing-foreign.jar",Map.of(entry.replace(".class","$Generator.class"),"foreign")),empty.toString()));
        }
    }
    @Test void harmIngressReviewCannotAuthorizeACompanionOrGenerator() throws Exception {
        var empty=jar("harm-ingress-empty.jar",Map.of());
        var entry="io/farfrontier/palemirror/frontier/v3/process/SecurityProcessModule.class";
        assertEquals(List.of(entry),FrontierV3GenerationArtifactBaseline.resolve(
                jar("harm-ingress-reviewed.jar",Map.of(entry,"reviewed")),empty.toString()).changedEntries());
        var diagnostic=ROOT+"FrontierV3SettlementDiagnostic.class";
        assertEquals(List.of(diagnostic),FrontierV3GenerationArtifactBaseline.resolve(
                jar("readiness-reviewed.jar",Map.of(diagnostic,"reviewed")),empty.toString()).changedEntries());
        assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                jar("readiness-foreign.jar",Map.of(diagnostic.replace(".class","$Generator.class"),"foreign")),empty.toString()));
        for(var foreign:List.of(entry.replace(".class","$Generator.class"),
                "io/farfrontier/palemirror/frontier/v3/model/FrontierBootstrapper.class"))
            assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                    jar("harm-ingress-foreign.jar",Map.of(foreign,"foreign")),empty.toString()));
    }
    @Test void combatComputationReviewCannotAuthorizeDamageReducersOrAnUnknownActorCompanion() throws Exception {
        var empty=jar("combat-computation-empty.jar",Map.of());
        for(var owner:List.of("model/GuardCombatCapability", "model/combat/CombatCapability", "model/combat/MeleeDecisionAdvice",
                "model/combat/MeleeDecisionAdvice$Invalidation", "model/combat/MeleeDecisionAdvice$Recommendation", "model/combat/MeleeApproach")) {
            var entry="io/farfrontier/palemirror/frontier/v3/"+owner+".class";
            assertEquals(List.of(entry),FrontierV3GenerationArtifactBaseline.resolve(jar("combat-reviewed.jar",Map.of(entry,"reviewed")),empty.toString()).changedEntries());
            assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                    jar("combat-unreviewed.jar",Map.of(entry.replace(".class","$Damage.class"),"foreign")),empty.toString()));
        }
        for(var entry:List.of(ROOT+"FrontierV3PekkoRuntime$Realtime.class",ROOT+"FrontierV3CombatDecisions.class",ROOT+"FrontierV3CombatExecutor$DecisionEpoch.class")) {
            assertEquals(List.of(entry),FrontierV3GenerationArtifactBaseline.resolve(jar("combat-actor-reviewed.jar",Map.of(entry,"reviewed")),empty.toString()).changedEntries());
            assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                    jar("combat-actor-foreign.jar",Map.of(entry.replace(".class","$Effect.class"),"foreign")),empty.toString()));
        }
        assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                jar("combat-foreign-reducer.jar",Map.of("io/farfrontier/palemirror/frontier/v3/model/combat/CombatTransitions.class","foreign")),empty.toString()));
    }
    @Test void tacticalPreparationDoesNotAuthorizeCombatEffectsOrUnknownGuardCompanions() throws Exception {
        var empty=jar("guard-preparation-empty.jar",Map.of());
        for(var owner:List.of("process/GuardProgressAdvice", "process/GuardProgressAdvice$1", "process/GuardProgressAdvice$1$1",
                "process/GuardPatrolProcess", "process/GuardPatrolProcess$Inputs", "model/combat/MeleePositions")) {
            var entry="io/farfrontier/palemirror/frontier/v3/"+owner+".class";
            assertEquals(List.of(entry),FrontierV3GenerationArtifactBaseline.resolve(
                    jar("guard-preparation-reviewed.jar",Map.of(entry,"reviewed")),empty.toString()).changedEntries());
            assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                    jar("guard-preparation-foreign.jar",Map.of(entry.replace(".class","$Effect.class"),"foreign")),empty.toString()));
        }
        for(var owner:List.of("model/combat/CombatTransitions", "model/GuardMissionSelected", "model/GuardEquipment")) {
            var entry="io/farfrontier/palemirror/frontier/v3/"+owner+".class";
            assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                    jar("guard-preparation-policy.jar",Map.of(entry,"foreign")),empty.toString()));
        }
    }
    @Test void scoutGeometryPreparationCannotAuthorizeUnknownLifecycleOrGenerationCompanions() throws Exception {
        var empty=jar("scout-preparation-empty.jar",Map.of());
        for (var owner : List.of("model/HiveGroundNavigation", "model/HiveGroundNavigation$ScoutRouteKey",
                "model/HiveGroundNavigation$ScoutRouteChoice", "model/HiveGroundNavigation$ScoutRouteStatistics", "process/HiveScoutPatrolProcess",
                "process/HiveScoutPatrolProcess$1", "process/HiveScoutPatrolProcess$1$1")) {
            var entry="io/farfrontier/palemirror/frontier/v3/"+owner+".class";
            assertEquals(List.of(entry),FrontierV3GenerationArtifactBaseline.resolve(
                    jar("scout-preparation-reviewed.jar",Map.of(entry,"reviewed")),empty.toString()).changedEntries());
            assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                    jar("scout-preparation-foreign.jar",Map.of(entry.replace(".class","$Generator.class"),"foreign")),empty.toString()));
        }
    }
    @Test void idleForestryReviewDoesNotAuthorizeNewProgressOwnersOrGenerators() throws Exception {
        var empty = jar("forestry-ready-empty.jar",Map.of());
        for (var owner : List.of("ForestryWorkProcess", "ForestryWorkProcess$2", "ForestryWorkProcess$3", "ScheduledReviewAdmission", "ScheduledReviewAdmission$1")) {
            var entry = "io/farfrontier/palemirror/frontier/v3/process/" + owner + ".class";
            assertEquals(List.of(entry),FrontierV3GenerationArtifactBaseline.resolve(
                    jar("forestry-ready-reviewed.jar",Map.of(entry,"reviewed")),empty.toString()).changedEntries());
            assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                    jar("forestry-ready-foreign.jar",Map.of(entry.replace(".class","$Generator.class"),"foreign")),empty.toString()));
        }
    }
    @Test void serviceGeometryPublicationReviewDoesNotAdmitUnknownCompanions() throws Exception {
        var empty = jar("service-cache-empty.jar", Map.of());
        for (var owner : List.of("ServicePointGeometryCache", "StorageServiceBoundaries", "ProductionServiceBoundaries", "ExtractionServiceBoundaries")) {
            var entry = "io/farfrontier/palemirror/frontier/v3/model/" + owner + ".class";
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("service-cache-reviewed.jar", Map.of(entry, "reviewed")), empty.toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("service-cache-foreign.jar", Map.of(entry.replace(".class", "$Bootstrap.class"), "foreign")), empty.toString()));
        }
    }
    @Test void technicalAdmissionReviewCannotAuthorizeUnknownOwnersOrCompanions() throws Exception {
        var empty = jar("admission-empty.jar", Map.of());
        for (var entry : List.of("io/farfrontier/palemirror/frontier/v3/kernel/ScheduledAdviceService.class",
                ROOT + "FrontierV3PekkoRuntime$1.class")) {
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("admission-reviewed.jar", Map.of(entry, "reviewed")), empty.toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("admission-foreign.jar", Map.of(entry.replace(".class", "$Owner.class"), "foreign")), empty.toString()));
        }
    }
    @Test void safetyChoiceReviewCannotAuthorizeADifferentPreviewOrGenerator() throws Exception {
        var empty=jar("safety-choice-empty.jar",Map.of());
        for(var owner:List.of("EvasionProcess$ReviewPrefix", "EvasionProcess$TargetRequest", "EvasionReviewAdvice",
                "EvasionReviewAdvice$1", "EvasionReviewAdvice$1$1", "EvasionReviewAdvice$1$1$1",
                "EvasionReviewAdvice$Search", "EvasionReviewAdvice$Target")) {
            var entry="io/farfrontier/palemirror/frontier/v3/process/"+owner+".class";
            assertEquals(List.of(entry),FrontierV3GenerationArtifactBaseline.resolve(
                    jar("safety-choice-reviewed.jar",Map.of(entry,"reviewed")),empty.toString()).changedEntries());
            assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                    jar("safety-choice-foreign.jar",Map.of(entry.replace(".class","$Generator.class"),"foreign")),empty.toString()));
        }
    }
    @Test void reviewedLandContinuationsCannotAuthorizeUnknownSearchOrEconomicCompanions() throws Exception {
        var empty=jar("sliced-land-empty.jar",Map.of());
        for(var owner:List.of("model/CultivationEconomicEvaluation$Preparation.class", "model/CultivationPlanning$LandInput.class",
                "model/FieldDevelopmentLand$Preparation.class", "model/FieldDevelopmentLand$Discovery.class",
                "model/geometry/ReachableSurfaceArea$Search.class", "process/SettlementEconomicPlanPreparation$Preparation.class")) {
            var entry="io/farfrontier/palemirror/frontier/v3/"+owner;
            assertEquals(List.of(entry),FrontierV3GenerationArtifactBaseline.resolve(
                    jar("sliced-land-reviewed.jar",Map.of(entry,"reviewed")),empty.toString()).changedEntries());
            assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                    jar("sliced-land-foreign.jar",Map.of(entry.replace(".class","$Generator.class"),"foreign")),empty.toString()));
        }
    }
    @Test void landPreparationReviewCannotAuthorizeAWorldGeneratorOrDifferentRuleResource() throws Exception {
        var empty=jar("land-preparation-empty.jar",Map.of());
        for(var entry:List.of("io/farfrontier/palemirror/frontier/v3/model/CultivationPlanning$Prepared.class",
                "io/farfrontier/palemirror/frontier/v3/model/FieldDevelopmentLand$Survey.class",
                "io/farfrontier/palemirror/frontier/v3/model/geometry/KnownBlockReadWitness.class",
                "io/farfrontier/palemirror/frontier/v3/process/CultivationProcessModule$1$1$1.class")) {
            assertEquals(List.of(entry),FrontierV3GenerationArtifactBaseline.resolve(jar("land-preparation-reviewed.jar",Map.of(entry,"reviewed")),empty.toString()).changedEntries());
            assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                    jar("land-preparation-foreign.jar",Map.of(entry.replace(".class","$Generator.class"),"foreign")),empty.toString()));
        }
        for(var entry:List.of("io/farfrontier/palemirror/frontier/v3/model/FrontierBootstrapper.class",
                "io/farfrontier/palemirror/frontier/v3/persistence/FrontierWorldStateCodec.class",
                "data/pale_mirror/frontier_rules/foreign.json"))
            assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                    jar("land-preparation-genesis.jar",Map.of(entry,"changed")),empty.toString()));
    }
    @Test void observerAndMarketAbsenceUpdatesCannotAuthorizeUnknownCompanions() throws Exception {
        var entries = List.of(ROOT + "FrontierV3DelayTrace.class", ROOT + "FrontierV3DelayTrace$Task.class",
                ROOT + "FrontierV3DelayTrace$Point.class", ROOT + "FrontierV3DelayTrace$State.class",
                "io/farfrontier/palemirror/frontier/v3/process/GoodsOpportunityInputs.class");
        var empty = jar("observer-absence-empty.jar", Map.of());
        for (var entry : entries) {
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("observer-absence-reviewed.jar", Map.of(entry, "reviewed")), empty.toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("observer-absence-foreign.jar", Map.of(entry.replace(".class", "$Generator.class"), "foreign")), empty.toString()));
        }
    }
    @Test void permitsOnlyExactFoodEffectFenceConsumers() throws Exception {
        for (var entry : List.of("io/farfrontier/palemirror/frontier/v3/model/ResidentMealPhysicalAuthority.class",
                ROOT + "FrontierV3ResidentMealPhysicalEffect.class")) {
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("food-fence-after.jar",Map.of(entry,"fixed")),jar("food-fence-before.jar",Map.of(entry,"old")).toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("food-fence-foreign.jar",Map.of(entry.replace(".class","$Generator.class"),"foreign")),
                    jar("food-fence-empty.jar",Map.of()).toString()));
        }
    }

    @Test void permitsOnlyReviewedRuntimeOpportunityCursorAndDeletionOfItsRetiredCarrier() throws Exception {
        String prefix = "io/farfrontier/palemirror/frontier/v3/model/navigation/";
        for (var owner : List.of("KnownLocalAccess.class", "KnownLocalAccess$Query.class", "KnownLocalAccess$Opportunity.class", "LocalOpportunitySearch.class",
                "LocalOpportunitySearch$Frontier.class", "LocalOpportunitySearch$Slice.class")) {
            var entry = prefix + owner;
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("opportunity-after.jar",Map.of(entry,"fixed")),jar("opportunity-before.jar",Map.of(entry,"old")).toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("opportunity-foreign.jar",Map.of(entry.replace(".class","$Generator.class"),"foreign")),
                    jar("opportunity-empty.jar",Map.of()).toString()));
        }
        var retired = prefix + "KnownLocalAccess$Frontier.class";
        var old = jar("opportunity-retired.jar",Map.of(retired,"old")); var empty = jar("opportunity-removed.jar",Map.of());
        assertEquals(List.of(retired), FrontierV3GenerationArtifactBaseline.resolve(empty,old.toString()).changedEntries());
        assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(old,empty.toString()));
    }

    @Test void retiredAdviceFutureCarrierCanOnlyBeDeleted() throws Exception {
        var entry=ROOT+"FrontierV3ScheduledPreparation$5.class";
        var old=jar("retired-advice-before.jar",Map.of(entry,"retired"));
        var removed=jar("retired-advice-after.jar",Map.of());
        assertEquals(List.of(entry),FrontierV3GenerationArtifactBaseline.resolve(removed,old.toString()).changedEntries());
        assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(old,removed.toString()));
        assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(
                jar("retired-advice-altered.jar",Map.of(entry,"foreign")),old.toString()));
    }

    @Test void executionLibraryNamesCannotAuthorizeDifferentBytesOrUnknownCompanions() throws Exception {
        var empty = jar("execution-empty.jar", Map.of());
        for (String entry : List.of("META-INF/jarjar/pekko-actor-typed_2.13-2.0.0.jar",
                "META-INF/jarjar/metadata.json", "META-INF/jarjar/foreign.jar",
                "io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PekkoRuntime$Generator.class",
                "io/farfrontier/palemirror/frontier/v3/kernel/ScheduledExecutionOwner$Generator.class",
                "io/farfrontier/palemirror/frontier/v3/kernel/ScheduledDispatchTurn$Generator.class",
                "io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianOpportunitySearch$Generator.class",
                "io/farfrontier/palemirror/frontier/v3/process/ResidentServiceExitAdvice$Generator.class",
                "io/farfrontier/palemirror/frontier/v3/kernel/FrontierEngines.class")) {
            var changed = jar("execution-altered-" + Math.abs(entry.hashCode()) + ".jar", Map.of(entry, "unreviewed"));
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(changed, empty.toString()));
        }
    }
    @Test void permitsOnlyReviewedRuntimeWaitingQueueOwners() throws Exception {
        for (var owner : List.of("ResidentMealServiceAccess.class", "ServiceAccessCoordinator.class", "ServiceAccessDemand$Presence.class")) {
            var entry = "io/farfrontier/palemirror/frontier/v3/model/" + owner;
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("queue-after.jar", Map.of(entry,"fixed")), jar("queue-before.jar",Map.of(entry,"old")).toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("queue-foreign.jar",Map.of(entry.replace(".class","$Generator.class"),"foreign")),
                    jar("queue-empty.jar",Map.of()).toString()));
        }
    }

    @Test void permitsOnlyExactReviewedSavedContactOwners() throws Exception {
        for (var owner : List.of("FungibleContainerLayout.class", "ReferenceContainerCustody.class",
                "AmbientPlacementPolicy.class", "ResidentMealGrounded.class",
                "navigation/PedestrianVerticalSettlement.class", "navigation/ActorMovementGrounded.class")) {
            var entry = "io/farfrontier/palemirror/frontier/v3/model/" + owner;
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("contact-after.jar", Map.of(entry, "fixed")), jar("contact-before.jar", Map.of(entry, "old")).toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("contact-foreign.jar", Map.of(entry.replace(".class", "$Generator.class"), "foreign")),
                    jar("contact-empty.jar", Map.of()).toString()));
        }
    }

    @Test void permitsOnlyExactReviewedNativeEndpointOwners() throws Exception {
        for (var owner : List.of("FrontierV3NativeStationAlignment", "FrontierV3MinecraftGoalNavigation")) {
            var entry = ROOT + owner + ".class";
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("endpoint-after.jar", Map.of(entry, "fixed")), jar("endpoint-before.jar", Map.of(entry, "old")).toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("endpoint-foreign.jar", Map.of(ROOT + owner + "$Generator.class", "foreign")),
                    jar("endpoint-empty.jar", Map.of()).toString()));
        }
    }

    @Test void permitsOnlyReviewedFieldRecoveryOwnersAndTheirExactCompanions() throws Exception {
        var entries = new ArrayList<String>();
        for (var owner : List.of("HarvestActivityCapability.class", "ResourceSiteDiagnosticProducer.class"))
            entries.add("io/farfrontier/palemirror/frontier/v3/model/" + owner);
        for (var owner : List.of("AmbientActorProcess.class", "ResourceSiteProcess.class", "ResourceSiteProcess$1.class"))
            entries.add("io/farfrontier/palemirror/frontier/v3/process/" + owner);
        for (var owner : List.of("FrontierV3DiagnosticJson.class", "FrontierV3HarvestDiagnosticJson.class",
                "FrontierV3ResourceFieldGrowthProjector.class", "FrontierV3ResourceFieldGrowthProjector$Result.class",
                "FrontierV3ResourceFieldWorkExecutor.class", "FrontierV3ResourceFieldWorkExecutor$1.class",
                "FrontierV3ResourceFieldObservationGameTests.class")) entries.add(ROOT + owner);
        for (var entry : entries) {
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("field-recovery-after.jar", Map.of(entry, "fixed")), jar("field-recovery-before.jar", Map.of(entry, "old")).toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("field-recovery-foreign.jar", Map.of(entry.replace(".class", "$Generator.class"), "foreign")),
                    jar("field-recovery-empty.jar", Map.of()).toString()));
        }
    }

    @Test void permitsOnlyReviewedEnvironmentalRuntimeAdmissionOwners() throws Exception {
        for (String owner : List.of("FrontierV3ServerRuntime.class", "FrontierV3CanonicalResumption.class",
                "FrontierV3ServerLifecycle.class", "FrontierV3EnvironmentalAdmission.class",
                "FrontierV3TerrainAdmissionGameTests.class", "FrontierV3TerrainAdmissionGameTests$1Producer.class")) {
            String entry = ROOT + owner;
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("environment-after.jar", Map.of(entry, "fixed")), jar("environment-before.jar", Map.of(entry, "old")).toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("environment-foreign.jar", Map.of(entry.replace(".class", "$Generator.class"), "foreign")),
                    jar("environment-empty.jar", Map.of()).toString()));
        }
    }
    @Test void permitsExactNativeServiceCompositionButRejectsUnreviewedCompanions() throws Exception {
        for (String owner : List.of("FrontierV3PhysicalService.class", "FrontierV3PhysicalLanes.class", "FrontierV3PhysicalExecutors.class",
                "FrontierV3PhysicalExecutorRegistry.class", "FrontierV3PhysicalExecutorRegistry$Definition.class",
                "FrontierV3PhysicalExecutorRegistry$Diagnostic.class", "FrontierV3PhysicalExecutorRegistry$Turn.class",
                "FrontierV3SceneBehaviorRegistry.class")) {
            String entry = ROOT + owner;
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("native-service-after.jar", Map.of(entry, "fixed")), jar("native-service-before.jar", Map.of(entry, "old")).toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("native-service-foreign.jar", Map.of(entry.replace(".class", "$Generator.class"), "foreign")),
                    jar("native-service-empty.jar", Map.of()).toString()));
        }
    }
    @Test void permitsOnlyExistingPersonalConsumableAdmissionOwners() throws Exception {
        for (String owner : List.of("ActorConsumables.class", "ActorConsumableUse.class")) {
            String entry = "io/farfrontier/palemirror/frontier/v3/model/" + owner;
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("consumable-after.jar", Map.of(entry, "fixed")), jar("consumable-before.jar", Map.of(entry, "old")).toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("consumable-foreign.jar", Map.of(entry.replace(".class", "$Generator.class"), "foreign")),
                    jar("consumable-empty.jar", Map.of()).toString()));
        }
    }
    @Test void permitsOnlyExactReviewedSeatUnloadOwners() throws Exception {
        for (String owner : List.of("FrontierV3ActorBodyController.class", "FrontierV3BodyObservation.class",
                "FrontierV3BodyObservationSave.class", "FrontierV3SeatContactGameTests.class", "mixin/FrontierV3EntityDepartureMixin.class",
                "FrontierV3ActorBodyController$Admission.class", "FrontierV3ActorBodyController$BirthRequest.class",
                "FrontierV3ActorBodyController$JoinedResidence.class", "FrontierV3ActorBodyController$Result.class",
                "FrontierV3BodyObservation$DepartingContact.class", "FrontierV3BodyObservation$Observation.class",
                "FrontierV3BodyObservationSave$LoadedPose.class")) {
            String entry = ROOT + owner;
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("seat-after.jar", Map.of(entry, "fixed")), jar("seat-before.jar", Map.of(entry, "old")).toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("seat-foreign.jar", Map.of(entry.replace(".class", "$Generator.class"), "foreign")),
                    jar("seat-empty.jar", Map.of()).toString()));
        }
    }
    @Test void permitsExactProfiledEgressOwnersButRejectsUnknownCompanions() throws Exception {
        for (String entry : List.of("io/farfrontier/palemirror/frontier/v3/model/KnownServiceExitNavigation.class",
                "io/farfrontier/palemirror/frontier/v3/model/ResourceAccessClearance.class",
                ROOT + "FrontierV3ServiceClearanceNavigation.class", ROOT + "FrontierV3LocalNavigationGameTests.class",
                ROOT + "FrontierV3NavigationShapeGameTests.class", ROOT + "FrontierV3BodyObservationGameTests.class")) {
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("egress-after.jar", Map.of(entry, "fixed")), jar("egress-before.jar", Map.of(entry, "old")).toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("egress-foreign.jar", Map.of(entry.replace(".class", "$Generator.class"), "foreign")),
                    jar("egress-empty.jar", Map.of()).toString()));
        }
    }
    @Test void permitsReviewedDepartureMethodsButRejectsNewNestedProducers() throws Exception {
        String root = "io/farfrontier/palemirror/frontier/v3/model/";
        for (var owner : List.of("ExtractionWorkSafety.class", "KnownPedestrianRouteKnowledge.class", "KnownPedestrianRouteKnowledge$FieldScope.class",
                "KnownPedestrianRouteKnowledge$FieldView.class", "KnownPedestrianRouteKnowledge$InteractionQuery.class",
                "KnownPedestrianRouteKnowledge$1.class", "KnownPedestrianRouteKnowledge$LocalRoutes.class", "PedestrianLocalDeparture.class",
                "ResourceSiteHarvestKnownNavigation.class", "ResourceStorageNavigation.class",
                "ShipmentEndpointComposition.class", "ShipmentEndpointPort.class", "StorageShipmentEndpointPort.class")) {
            var entry = root + owner;
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("departure-after.jar", Map.of(entry, "fixed")), jar("departure-before.jar", Map.of(entry, "old")).toString()).changedEntries());
            var unknown = entry.replace(".class", "$Generator.class");
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("departure-foreign.jar", Map.of(unknown, "foreign")), jar("departure-empty.jar", Map.of()).toString()));
        }
    }
    @Test void permitsOnlyTheReviewedBodyDemandOwner() throws Exception {
        for (String owner : List.of("FrontierV3AmbientActorExecutor.class", "FrontierV3AmbientActorExecutor$JoinDisposition.class",
                "FrontierV3AmbientActorExecutor$ObservedPosition.class", "FrontierV3AmbientActorExecutor$Result.class",
                "FrontierV3AmbientActorExecutor$SceneCarrierFenceResult.class")) {
            String entry = ROOT + owner;
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("body-demand-after.jar", Map.of(entry, "fixed")), jar("body-demand-before.jar", Map.of(entry, "old")).toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("body-demand-foreign.jar", Map.of(entry.replace(".class", "$Generator.class"), "foreign")),
                    jar("body-demand-empty.jar", Map.of()).toString()));
        }
    }
    @TempDir Path directory;
    private static final String ROOT = "io/farfrontier/palemirror/internal/frontier/v3/";
    private Path jar(String name, Map<String, String> entries) throws Exception {
        var path = directory.resolve(name);
        try (var output = new ZipOutputStream(Files.newOutputStream(path))) {
            for (var entry : new TreeMap<>(entries).entrySet()) {
                output.putNextEntry(new ZipEntry(entry.getKey())); output.write(entry.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8)); output.closeEntry();
            }
        }
        return path;
    }
    @Test void normalStartupUsesTheActualArtifactWithoutAnOverride() throws Exception {
        Path artifact = directory.resolve("development-classes");
        assertEquals(artifact, FrontierV3GenerationArtifactBaseline.resolve(artifact, "").path());
    }
    @Test void verifiesNeutralDeltaAndRetainsBothActualArtifactIdentities() throws Exception {
        var before = Map.of(ROOT + "FrontierV3PendingProjection.class", "old", "worldgen/biome.json", "same");
        var after = new HashMap<>(before); after.put(ROOT + "FrontierV3PendingProjection.class", "new");
        after.put(ROOT + "FrontierV3PendingProjection$1.class", "cursor");
        after.put(ROOT + "client/FrontierV3PilotClientChunks.class", "observer");
        Path old = jar("baseline.jar", before), current = jar("runtime.jar", after);
        var verified = FrontierV3GenerationArtifactBaseline.resolve(current, old.toString());
        assertEquals(old, verified.path()); assertEquals(3, verified.changedEntries().size());
        assertTrue(verified.baselineSha256().matches("[a-f0-9]{64}"));
        assertNotEquals(verified.baselineSha256(), verified.runtimeSha256());
    }
    @Test void rejectsChangedGenerationResourcesMixinsBootstrapAndDependencies() throws Exception {
        for (var entry : List.of("data/pale_mirror/worldgen/noise_settings/world.json", "data/pale_mirror/tags/worldgen/biome/candidate.json",
                ROOT + "FrontierV3NaturalGenesis.class", ROOT + "mixin/FrontierV3TreeCaptureMixin.class",
                "META-INF/jarjar/frontier.jar", "META-INF/neoforge.mods.toml")) {
            Path old = jar("before.jar", Map.of(entry, "old")), current = jar("after.jar", Map.of(entry, "new"));
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(current, old.toString()), entry);
        }
    }
    @Test void permitsOnlyTheReviewedPostGenesisCourtesyOwnerInTheDomain() throws Exception {
        String owner="io/farfrontier/palemirror/frontier/v3/process/ResidentServiceTurnover.class";
        Path old=jar("before.jar",Map.of(owner,"old")), current=jar("after.jar",Map.of(owner,"fixed"));
        assertEquals(List.of(owner),FrontierV3GenerationArtifactBaseline.resolve(current,old.toString()).changedEntries());
        for(String entry:List.of(owner.replace(".class","Generator.class"),
                "io/farfrontier/palemirror/frontier/v3/model/FrontierBootstrapper.class",
                "io/farfrontier/palemirror/frontier/v3/model/FrontierRulesets.class",
                "io/farfrontier/palemirror/frontier/v3/process/ResidentMealProcessGenerator.class",
                "io/farfrontier/palemirror/frontier/v3/process/ResidentMealProcess$Generator.class",
                "io/farfrontier/palemirror/frontier/v3/persistence/FrontierWorldStateCodec.class")) {
            Path changed=jar("foreign.jar",Map.of(owner,"fixed",entry,"foreign"));
            assertThrows(IllegalStateException.class,()->FrontierV3GenerationArtifactBaseline.resolve(changed,old.toString()),entry);
        }
    }
    @Test void rejectsAddedOrRemovedGenerationInputsAndLookalikeClassNames() throws Exception {
        for (var entry : List.of(ROOT + "FrontierV3PendingProjectionGenerator.class", "data/new/worldgen/biome/new.json")) {
            Path empty = jar("empty.jar", Map.of()), added = jar("added.jar", Map.of(entry, "new"));
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(added, empty.toString()));
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(empty, added.toString()));
        }
    }
    @Test void permitsExactPostGenesisMealRecoveryOwnersButNotTheirLookalikes() throws Exception {
        String seat = "io/farfrontier/palemirror/frontier/v3/model/SeatAccessClearance.class";
        assertEquals(List.of(seat), FrontierV3GenerationArtifactBaseline.resolve(
                jar("seat-after.jar", Map.of(seat, "fixed")), jar("seat-before.jar", Map.of(seat, "old")).toString()).changedEntries());
        assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                jar("seat-foreign.jar", Map.of(seat.replace(".class", "Generator.class"), "foreign")), jar("seat-empty.jar", Map.of()).toString()));
        String meal = "io/farfrontier/palemirror/frontier/v3/process/ResidentMealProcess.class";
        assertEquals(List.of(meal), FrontierV3GenerationArtifactBaseline.resolve(
                jar("meal-after.jar", Map.of(meal, "fixed")), jar("meal-before.jar", Map.of(meal, "old")).toString()).changedEntries());
        String helper = meal.replace(".class", "$1.class");
        assertEquals(List.of(helper), FrontierV3GenerationArtifactBaseline.resolve(
                jar("helper-after.jar", Map.of(helper, "debug-lines")), jar("helper-before.jar", Map.of(helper, "old-lines")).toString()).changedEntries());
        for (var owner : List.of("FrontierV3ResidentMealDepartureRecovery", "FrontierV3MinecraftOperation", "FrontierV3OperationConfirmation")) {
            var entry = ROOT + owner + ".class";
            Path old = jar("before.jar", Map.of(entry, "old")), current = jar("after.jar", Map.of(entry, "fixed"));
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(current, old.toString()).changedEntries());
            Path foreign = jar("foreign.jar", Map.of(entry, "fixed", ROOT + owner + "Generator.class", "foreign"));
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(foreign, old.toString()));
        }
    }
    @Test void permitsExactYieldedFieldRecoveryOwnersWithoutWideningGenerationAdmission() throws Exception {
        for (String entry : List.of(
                "io/farfrontier/palemirror/frontier/v3/model/FrontierResourceSiteHarvestSceneSupport.class",
                "io/farfrontier/palemirror/frontier/v3/model/FrontierResourceSiteHarvestSceneSupport$Candidate.class",
                "io/farfrontier/palemirror/frontier/v3/model/ResourceSiteHarvestScenePreparationAborted.class",
                "io/farfrontier/palemirror/frontier/v3/process/FrontierResourceSiteProcessModule.class",
                "io/farfrontier/palemirror/frontier/v3/model/KnownPedestrianRouteKnowledge$JourneyKey.class",
                "io/farfrontier/palemirror/frontier/v3/model/KnownPedestrianRouteKnowledge$Passage.class",
                "io/farfrontier/palemirror/frontier/v3/model/KnownPedestrianRouteKnowledge$Passage$Reach.class",
                "io/farfrontier/palemirror/frontier/v3/model/KnownPedestrianRouteKnowledge$SettlementPassage.class",
                "io/farfrontier/palemirror/frontier/v3/model/SafetyActivityCapability.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/Evasion.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/EvasionEvent.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/EvasionEvent$Perceived.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/EvasionEvent$Started.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/EvasionEvent$Destination.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/EvasionEvent$Ended.class",
                "io/farfrontier/palemirror/frontier/v3/model/combat/EvasionTransitions.class",
                "io/farfrontier/palemirror/frontier/v3/model/DiagnosticProducerContract.class",
                "io/farfrontier/palemirror/frontier/v3/persistence/EvasionPayloadCodecs.class",
                "io/farfrontier/palemirror/frontier/v3/persistence/EvasionPayloadCodecs$1.class",
                "io/farfrontier/palemirror/frontier/v3/process/EvasionProcess.class",
                "io/farfrontier/palemirror/frontier/v3/process/EvasionProcessModule.class",
                ROOT + "FrontierV3EvasionObserver.class",
                ROOT + "FrontierV3CombatTrace.class",
                "io/farfrontier/palemirror/frontier/v3/model/OutwardServiceGeometry.class",
                "io/farfrontier/palemirror/frontier/v3/model/OutwardServiceGeometry$Version.class",
                "io/farfrontier/palemirror/frontier/v3/process/ServiceExitMovementProvider.class",
                "io/farfrontier/palemirror/frontier/v3/model/ServiceClearanceRoutes.class",
                "io/farfrontier/palemirror/frontier/v3/model/ServiceAreaDestinations.class",
                ROOT + "FrontierV3PedestrianCourtesy.class",
                ROOT + "FrontierV3HarvestSceneStandingAdmission.class",
                ROOT + "FrontierV3ResourceSiteHarvestSceneExecutor.class")) {
            var old = jar("field-before.jar", Map.of(entry, "old"));
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("field-after.jar", Map.of(entry, "fixed")), old.toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("field-forged.jar", Map.of(entry.replace(".class", "Generator.class"), "foreign")), old.toString()));
        }
    }
    @Test void missingBaselineFailsClosedInsteadOfChangingTheWorldSource() {
        assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(directory.resolve("runtime.jar"), directory.resolve("missing.jar").toString()));
    }
    @Test void permitsReadOnlyMiningDiagnosticWithoutItsGenerationNamesake() throws Exception {
        String owner = ROOT + "FrontierV3ExtractionDiagnosticJson.class";
        var before = jar("mining-before.jar", Map.of(owner, "old"));
        assertEquals(List.of(owner), FrontierV3GenerationArtifactBaseline.resolve(
                jar("mining-after.jar", Map.of(owner, "fixed")), before.toString()).changedEntries());
        assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                jar("mining-forged.jar", Map.of(owner.replace(".class", "Generator.class"), "foreign")), before.toString()));
    }
    @Test void permitsLiveRouteRefinementWithoutAdmittingGeneratorOrUnknownNestedOwners() throws Exception {
        for (String name : List.of("FrontierV3RouteNavigation", "FrontierV3RouteNavigation$Leg",
                "FrontierV3RouteNavigation$Retry", "FrontierV3RouteNavigation$Planned")) {
            String entry = ROOT + name + ".class";
            var before = jar("route-before.jar", Map.of(entry, "old"));
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("route-after.jar", Map.of(entry, "fixed")), before.toString()).changedEntries());
        }
        for (String name : List.of("FrontierV3RouteNavigationGenerator", "FrontierV3RouteNavigation$Generator",
                "FrontierV3GoalNavigationGenerator", "FrontierV3PedestrianTraffic$Generator")) {
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("route-forged.jar", Map.of(ROOT + name + ".class", "foreign")),
                    jar("route-empty.jar", Map.of()).toString()));
        }
    }
    @Test void permitsOnlyReviewedHarvestRefusalCodecEntries() throws Exception {
        String codec = "io/farfrontier/palemirror/frontier/v3/persistence/ResourceSitePayloadCodecs";
        for (String entry : List.of(codec + ".class", codec + "$8.class"))
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("refusal-after.jar", Map.of(entry, "fixed")),
                    jar("refusal-before.jar", Map.of(entry, "old")).toString()).changedEntries());
        for (String entry : List.of(codec + "$9.class", codec + "$Generator.class"))
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("refusal-foreign.jar", Map.of(entry, "foreign")), jar("refusal-empty.jar", Map.of()).toString()));
    }
    @Test void permitsOnlyReviewedPostGenesisWaitingAndWakeOwners() throws Exception {
        for (String entry : List.of(ROOT + "FrontierV3GoalNavigation.class", ROOT + "FrontierV3GoalNavigation$CapturedPermission.class",
                ROOT + "FrontierV3ServiceApproachNavigation.class", ROOT + "FrontierV3ServiceApproachNavigation$WaitingDirective.class",
                ROOT + "FrontierV3StandingPosition.class", ROOT + "FrontierV3BodyPlacementGameTests.class",
                ROOT + "FrontierV3BodyPlacement.class", ROOT + "FrontierV3BodyPlacement$Permission.class",
                ROOT + "FrontierV3BodyPlacement$Rejection.class", ROOT + "FrontierV3BodyPlacement$Selection.class",
                ROOT + "FrontierV3SceneExecutor.class",
                ROOT + "FrontierV3RouteNavigationGameTests.class",
                "io/farfrontier/palemirror/frontier/v3/model/ServiceBoundaryComposition.class",
                "io/farfrontier/palemirror/frontier/v3/model/ServiceClearanceTargets.class",
                "io/farfrontier/palemirror/frontier/v3/model/ServiceClearanceTargets$Selection.class",
                "io/farfrontier/palemirror/frontier/v3/process/ResidentActivityProcess.class")) {
            var before = jar("waiting-before.jar", Map.of(entry, "old"));
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("waiting-after.jar", Map.of(entry, "fixed")), before.toString()).changedEntries());
        }
        for (String entry : List.of(ROOT + "FrontierV3GoalNavigation$Generator.class",
                ROOT + "FrontierV3StandingPosition$Generator.class", ROOT + "FrontierV3StandingPositionGenerator.class",
                ROOT + "FrontierV3BodyPlacement$Permission$Generator.class", ROOT + "FrontierV3BodyPlacement$ForeignRoute.class",
                ROOT + "FrontierV3SceneExecutor$Generator.class",
                ROOT + "FrontierV3ServiceApproachNavigation$Generator.class",
                "io/farfrontier/palemirror/frontier/v3/model/ServiceBoundaryComposition$Generator.class",
                "io/farfrontier/palemirror/frontier/v3/model/ServiceClearanceTargets$Generator.class",
                "io/farfrontier/palemirror/frontier/v3/model/KnownPedestrianRouteKnowledge$Generator.class",
                "io/farfrontier/palemirror/frontier/v3/worldgen/NativeSettlementBootstrap.class"))
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("waiting-forged.jar", Map.of(entry, "foreign")), jar("waiting-empty.jar", Map.of()).toString()));
    }
    @Test void permitsOnlyReviewedNativeCourtesyDependenciesAndDiningPolicy() throws Exception {
        for (String entry : List.of(ROOT + "FrontierV3CourtesyPassage.class", ROOT + "FrontierV3CourtesyPassage$Claim.class",
                ROOT + "FrontierV3PedestrianTraffic.class", ROOT + "FrontierV3PedestrianTraffic$1.class",
                ROOT + "FrontierV3PedestrianYieldRequests.class", ROOT + "FrontierV3PedestrianYieldRequests$Blocker.class",
                ROOT + "FrontierV3PedestrianYieldRequests$Link.class", ROOT + "FrontierV3PedestrianYieldRequests$Request.class",
                ROOT + "FrontierV3ResidentMealNavigation.class", ROOT + "FrontierV3RouteNavigationGameTests$CourtesyFixtureStore.class",
                "io/farfrontier/palemirror/frontier/v3/model/ResidentMealKnownNavigation.class")) {
            var before = jar("courtesy-before.jar", Map.of(entry, "old"));
            assertEquals(List.of(entry), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("courtesy-after.jar", Map.of(entry, "fixed")), before.toString()).changedEntries());
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("courtesy-forged.jar", Map.of(entry.replace(".class", "$Generator.class"), "foreign")), before.toString()));
        }
    }
    @Test void permitsCurrentResourceGeometryOwnersWithoutChangingBootstrapGround() throws Exception {
        for (String owner : List.of(
                "io/farfrontier/palemirror/frontier/v3/model/RetainedNavigationGeometry.class",
                "io/farfrontier/palemirror/frontier/v3/model/RetainedNavigationGeometry$1.class",
                "io/farfrontier/palemirror/frontier/v3/model/LandUseExclusions.class")) {
            var before = jar("collision-before.jar", Map.of(owner, "old"));
            assertEquals(List.of(owner), FrontierV3GenerationArtifactBaseline.resolve(
                    jar("collision-after.jar", Map.of(owner, "fixed")), before.toString()).changedEntries());
        }
        for (String owner : List.of("RetainedNavigationGeometryGenerator", "LandUseExclusionsGenerator", "LandUseExclusions$1", "DevelopmentGroundKnowledge", "KnownPedestrianGround", "FrontierBootstrapper")) {
            String entry = "io/farfrontier/palemirror/frontier/v3/model/" + owner + ".class";
            assertThrows(IllegalStateException.class, () -> FrontierV3GenerationArtifactBaseline.resolve(
                    jar("collision-forged.jar", Map.of(entry, "foreign")), jar("collision-empty.jar", Map.of()).toString()));
        }
    }
}
