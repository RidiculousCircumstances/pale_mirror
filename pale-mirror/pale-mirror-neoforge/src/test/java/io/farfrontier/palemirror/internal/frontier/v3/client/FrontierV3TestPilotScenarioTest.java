package io.farfrontier.palemirror.internal.frontier.v3.client;

import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FrontierV3TestPilotScenarioTest {
    @Test void fieldCarrierResolvesItsActualPublishedCropPosition() throws java.io.IOException {
        var source = java.nio.file.Files.readString(java.nio.file.Path.of("..", "tools", "frontier-v3-test-pilot", "scenarios", "live-natural-owned-field-cold-to-hot.json"));
        assertDoesNotThrow(() -> FrontierV3TestPilotScenario.parse(source));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse(source.replace("firstFieldCrop", "unpublishedFieldPosition")));
    }
    @Test void rangedCoverCarrierRejectsUnboundedAndForeignPlacementAnchors() throws java.io.IOException {
        var source=java.nio.file.Files.readString(java.nio.file.Path.of("..","tools","frontier-v3-test-pilot","scenarios","live-owned-guard-ranged-cover-window.json"));
        assertDoesNotThrow(()->FrontierV3TestPilotScenario.parse(source));
        var declaration=JsonParser.parseString(source).getAsJsonObject();
        var cover=declaration.getAsJsonArray("actions").asList().stream().map(value->value.getAsJsonObject())
                .filter(value->value.get("type").getAsString().equals("exercise_ranged_cover")).findFirst().orElseThrow();
        cover.addProperty("workerId","job:foreign");
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(declaration.toString()));
        var placementDeclaration=JsonParser.parseString("""
                {"schema":1,"actions":[{"type":"place","item":"minecraft:oak_door","timeoutMs":3000,
                "position":{"diagnostic":{"view":"actor","id":"resident:1-22","field":"position"},"offset":{"x":1,"y":0,"z":0}}}]}
                """).getAsJsonObject();
        var placement=placementDeclaration.getAsJsonArray("actions").get(0).getAsJsonObject();
        var position=placement.getAsJsonObject("position");position.getAsJsonObject("offset").addProperty("x",33);
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(placementDeclaration.toString()));
        position.getAsJsonObject("offset").addProperty("x",1);position.getAsJsonObject("diagnostic").addProperty("id","job:foreign");
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(placementDeclaration.toString()));
        placement.add("position",JsonParser.parseString("{\"x\":1,\"y\":64,\"z\":1,\"offset\":{\"x\":1,\"y\":0,\"z\":0}}"));
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(placementDeclaration.toString()));
    }
    @Test void naturalTownCarrierAdmitsPublishedOverviewAnchorsAndRejectsUnknownFields() throws java.io.IOException {
        var source=java.nio.file.Files.readString(java.nio.file.Path.of("..","tools","frontier-v3-test-pilot",
                "scenarios","live-natural-world-layout.json"));
        assertEquals(47,FrontierV3TestPilotScenario.parse(source).actionCount());
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(source.replace("layout.overviewView","layout.unpublishedView")));
    }
    @Test void crossbowCarriersAgreeWithTheNativeReadOnlyDiagnosticSelectorSchema() throws java.io.IOException {
        for(var name:java.util.List.of("live-crossbow-equipment-supply","live-crossbow-support-fire")){
            var declaration=java.nio.file.Files.readString(java.nio.file.Path.of("..","tools","frontier-v3-test-pilot","scenarios",name+".json"));
            org.junit.jupiter.api.Assertions.assertDoesNotThrow(()->FrontierV3TestPilotScenario.parse(declaration));
            assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(declaration.replace("crossbowName","undeclaredGuardName")));
        }
    }
    @Test void actualStationFacingCarrierRequiresAResolvableTargetAndRealWorkSamples() throws java.io.IOException {
        var source=java.nio.file.Files.readString(java.nio.file.Path.of("..","tools","frontier-v3-test-pilot",
                "scenarios","disposable-station-work-facing.json"));
        assertEquals(18,FrontierV3TestPilotScenario.parse(source).actionCount());
        var declaration=JsonParser.parseString(source).getAsJsonObject();
        var motion=declaration.getAsJsonArray("actions").get(9).getAsJsonObject();
        motion.remove("requiredWorkGestures");
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(declaration.toString()));
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(source.replace("\"field\": \"position\"","\"field\": \"foreignTarget\"")));
    }
    @Test void actualDiningPoseCarrierAndItsRecoverySegmentAreAcceptedBeforeClientLaunch() throws java.io.IOException {
        var source=java.nio.file.Files.readString(java.nio.file.Path.of("..","tools","frontier-v3-test-pilot",
                "scenarios","disposable-northwatch-dining-pose-cycle.json"));
        var declaration=JsonParser.parseString(source).getAsJsonObject();
        assertEquals(23,FrontierV3TestPilotScenario.parse(source).actionCount());
        int split=declaration.getAsJsonObject("restart").get("afterAction").getAsInt();
        var actions=new com.google.gson.JsonArray();var frames=new com.google.gson.JsonArray();
        var all=declaration.getAsJsonArray("actions");
        for(int index=split;index<all.size();index++)actions.add(all.get(index).deepCopy());
        for(var item:declaration.getAsJsonArray("frames")){
            var frame=item.getAsJsonObject().deepCopy();int after=frame.get("after").getAsInt();
            if(after>split){frame.addProperty("after",after-split);frames.add(frame);}
        }
        declaration.add("setup",new com.google.gson.JsonArray());declaration.add("actions",actions);declaration.add("frames",frames);
        var recovered=declaration.toString();
        assertEquals(17,FrontierV3TestPilotScenario.parse(recovered).actionCount());
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(recovered.replace("1.5","16.1")));
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(recovered.replace("resident:1-11","container:foreign")));
    }
    @Test void acceptsReadOnlyPlayerHealthObservationButRejectsUnboundedOrInvertedPredicates() {
        String value="{\"schema\":1,\"actions\":[{\"type\":\"wait_until_player_health\",\"minimum\":1,\"maximum\":19,\"timeoutMs\":30000}]}";
        assertEquals(1,FrontierV3TestPilotScenario.parse(value).actionCount());
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(value.replace("\"maximum\":19","\"maximum\":0")));
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(value.replace("30000","120001")));
    }
    @Test void healthBaselineChecksTheObservedPacketRatherThanAssumingNoEarlierHit() throws java.io.IOException {
        var observer=new FrontierV3PilotPlayerHealth();
        var capture=JsonParser.parseString("{\"minimum\":1,\"captureAs\":\"dodge\"}").getAsJsonObject();
        var check=JsonParser.parseString("{\"minimumFrom\":\"dodge\"}").getAsJsonObject();
        assertThrows(IllegalArgumentException.class,()->observer.reached(94,check));
        org.junit.jupiter.api.Assertions.assertTrue(observer.reached(94,capture));
        org.junit.jupiter.api.Assertions.assertFalse(observer.reached(88,check));
        org.junit.jupiter.api.Assertions.assertTrue(observer.reached(94,check));
        org.junit.jupiter.api.Assertions.assertTrue(observer.reached(95,check));
        var hit=JsonParser.parseString("{\"belowFrom\":\"dodge\"}").getAsJsonObject();
        org.junit.jupiter.api.Assertions.assertFalse(observer.reached(94,hit),"an already wounded pilot is not evidence of another hit");
        org.junit.jupiter.api.Assertions.assertFalse(observer.reached(95,hit),"healing cannot satisfy a new damage observation");
        org.junit.jupiter.api.Assertions.assertTrue(observer.reached(88,hit));
        observer.clear();
        assertThrows(IllegalArgumentException.class,()->observer.reached(95,check));
        assertThrows(IllegalArgumentException.class,()->observer.reached(88,hit),"restart cannot retain a previous run's health baseline");
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(
                "{\"schema\":1,\"actions\":[{\"type\":\"wait_until_player_health\",\"minimumFrom\":\"same\",\"belowFrom\":\"same\",\"timeoutMs\":1000}]}"));
        var declaration=java.nio.file.Files.readString(java.nio.file.Path.of("..","tools","frontier-v3-test-pilot",
                "scenarios","disposable-melee-tactics-restart.json"));
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(()->FrontierV3TestPilotScenario.parse(declaration));
        var escape=java.nio.file.Files.readString(java.nio.file.Path.of("..","tools","frontier-v3-test-pilot",
                "scenarios","disposable-threat-response-restart.json"));
        assertEquals(13,FrontierV3TestPilotScenario.parse(escape).actionCount());
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(declaration.replace("before-dodge","")));
        var response=java.nio.file.Files.readString(java.nio.file.Path.of("..","tools","frontier-v3-test-pilot",
                "scenarios","live-pekko-guard-response.json"));
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(()->FrontierV3TestPilotScenario.parse(response));
    }
    @Test void actualLocalDefenceAndRestartCarrierIsAcceptedBeforeLaunchingAClient() throws java.io.IOException {
        var declaration=java.nio.file.Files.readString(java.nio.file.Path.of("..","tools","frontier-v3-test-pilot",
                "scenarios","disposable-security-response-restart.json"));
        assertEquals(12,FrontierV3TestPilotScenario.parse(declaration).actionCount());
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(
                "{\"schema\":1,\"actions\":[{\"type\":\"visit_nearest_entity\",\"entityType\":\"minecraft:villager\","
                        +"\"nameContains\":\"Guard\",\"workerId\":\"container:foreign\",\"maxDistance\":64,\"timeoutMs\":30000}]}"));
    }
    @Test void receivedGuardPursuitWaypointHasABoundedPlayerOnlyOffset() throws java.io.IOException {
        var source=java.nio.file.Files.readString(java.nio.file.Path.of("..","tools","frontier-v3-test-pilot",
                "scenarios","live-native-melee-pursuit-continuation.json"));
        assertEquals(10,FrontierV3TestPilotScenario.parse(source).actionCount());
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(source.replace("\"standOff\": 8","\"standOff\": 16.1")));
    }
    @Test void ordinarySaplingGrowthDeclarationHasBoundedNativeItemUse() throws java.io.IOException {
        var source = java.nio.file.Files.readString(java.nio.file.Path.of("..", "tools", "frontier-v3-test-pilot",
                "scenarios", "disposable-forestry-growth-intervention.json"));
        assertEquals(17, FrontierV3TestPilotScenario.parse(source).actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse(source.replace("\"uses\": 16", "\"uses\": 0")));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse(source.replace("\"uses\": 16", "\"uses\": 33")));
    }
    @Test void actualAdjacentQuarryDeclarationIsAcceptedByTheNativeParserBeforeClientLaunch() throws java.io.IOException {
        var declaration = java.nio.file.Files.readString(java.nio.file.Path.of("..", "tools", "frontier-v3-test-pilot",
                "scenarios", "live-quarry-adjacent-development.json"));
        var scenario = FrontierV3TestPilotScenario.parse(declaration);
        assertEquals(2, scenario.setupCount()); assertEquals(9, scenario.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse(
                declaration.replace("firstAdjacentSource", "arbitraryPrivateState")));
    }
    @Test void actualFarmerMealDeclarationAndDiagnosticNamesAreAcceptedBeforeAnyClientRun() throws java.io.IOException {
        var declaration = java.nio.file.Files.readString(java.nio.file.Path.of("..", "tools", "frontier-v3-test-pilot",
                "scenarios", "disposable-resident-worker-meal.json"));
        assertEquals(12, FrontierV3TestPilotScenario.parse(declaration).actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse(
                declaration.replace("\"field\":\"name\"", "\"field\":\"privateAuthority\"")));
    }
    @Test void actualShipmentDeclarationIsAcceptedByTheNativeParserBeforeLaunchingAClient() throws java.io.IOException {
        var declaration = java.nio.file.Files.readString(java.nio.file.Path.of("..", "tools", "frontier-v3-test-pilot",
                "scenarios", "disposable-goods-shipment-hot-cold-restart.json"));
        assertEquals(17, FrontierV3TestPilotScenario.parse(declaration).actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse(
                declaration.replace("\"field\": \"actorBody\"", "\"field\": \"undeclaredPosition\"")));
    }

    @Test
    void crossDimensionVisitAlwaysBindsTheExactPlayerAsTheTeleportExecutor() {
        assertEquals("execute as PMTestPilot in pale_mirror:frontier_graybox run tp @s 137 65 14",
                FrontierV3TestPilotClient.crossDimensionVisitCommand("PMTestPilot", "pale_mirror:frontier_graybox",
                        FrontierV3PilotVisitTarget.fromClientFeet(new BlockPos(137, 65, 14))));
    }

    @Test
    void parsesSetupSeparatelyFromEvidenceActions() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"setup":[{"type":"command","command":"/tp PMTestPilot 0 64 0"}],
                "actions":[{"type":"wait_until_block","position":{"x":1,"y":64,"z":1},"block":"minecraft:wheat","timeoutMs":1000}]}""");
        assertEquals(1, parsed.setupCount());
        assertEquals(1, parsed.actionCount());
    }

    @Test
    void permitsOnlyOneBoundedOffsetFromAReadOnlyVisitAnchor() {
        assertEquals(1, FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"visit","dimension":"pale_mirror:frontier_graybox",
                "position":{"diagnostic":{"view":"site","id":"site:7-wheat-field","field":"lastCrop"}},
                "offset":{"x":-4,"y":0,"z":-8},"settleMs":1000}]}""").actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"visit","dimension":"pale_mirror:frontier_graybox",
                "position":{"diagnostic":{"view":"site","id":"site:7-wheat-field","field":"lastCrop"}},
                "offset":{"x":33,"y":0,"z":0},"settleMs":1000}]}"""));
    }

    @Test
    void permitsOnlyTheBoundedExhaustiveCurrentFacilityProbe() {
        assertEquals(1, FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"assert_complete_resource_site","siteId":"site:7-wheat-field",
                "completedCropSlots":1,"timeoutMs":30000}]}""").actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"assert_complete_resource_site","siteId":"site:7-wheat-field",
                "completedCropSlots":65,"timeoutMs":30000}]}"""));
    }

    @Test
    void currentFacilityProbeRetainsTheDiagnosedGrowthStageInsteadOfAssumingMaturity() {
        assertEquals(2, FrontierV3ResourceSiteFacilityProbe.expectedCropStage(JsonParser.parseString("""
                {"phase":"GROWING","growthStage":2}
                """).getAsJsonObject(), "site:7-wheat-field"));
        assertThrows(IllegalStateException.class, () -> FrontierV3ResourceSiteFacilityProbe.expectedCropStage(JsonParser.parseString("""
                {"phase":"GROWING"}
                """).getAsJsonObject(), "site:7-wheat-field"));
    }

    @Test
    void rejectsUnknownActionBeforeTheVisibleClientConnects() {
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"rewrite_canon"}]}"""));
    }

    @Test
    void visualFramesAreCleanByDefaultAndCannotBeDuplicated() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait","ms":0}],"frames":[{"after":1,"name":"clean-frame"}]}""");
        assertEquals(1, parsed.actionCount());
        assertEquals(1, parsed.frames().size());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait","ms":0}],"frames":[
                {"after":1,"name":"one"},{"after":1,"name":"two"}]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"hud","visible":false}]}"""));
    }

    @Test
    void acceptsOnlyBoundedReadOnlyDiagnosticWaitPredicates() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"site","id":"site:1-wheat-field",
                "expect":{"growthStage":7},"timeoutMs":180000}]}""");
        assertEquals(1, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"site","id":"site:1-wheat-field",
                "expect":[],"timeoutMs":180000}]}"""));
        assertEquals(1, FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"site","id":"site:1-wheat-field",
                "expect":{"phase":"HARVESTING","growthEpoch":1},"requireIncreaseAt":"growthStage","timeoutMs":600000}]}""").actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"site","id":"site:1-wheat-field",
                "expect":{"phase":"HARVESTING","growthEpoch":1},"timeoutMs":600000}]}"""));
        assertEquals(1, FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"site","id":"site:1-wheat-field",
                "expect":{"growthStage":7},"requireIncreaseAt":"growthEpoch","timeoutMs":180000}]}""").actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"site","id":"site:1-wheat-field",
                "expect":{"growthStage":7},"requireIncreaseAt":"growth epoch","timeoutMs":180000}]}"""));
        assertEquals(1, FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"actor","id":"resident:1-1",
                "expect":{"status":"ok"},"pollIntervalMs":50,"timeoutMs":30000}]}""").actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"actor","id":"resident:1-1",
                "expect":{"status":"ok"},"pollIntervalMs":49,"timeoutMs":30000}]}"""));
    }

    @Test
    void acceptsTheReadOnlyGlobalPerformanceDiagnosticWithoutAnObjectIdentity() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"performance","id":"",
                "expect":{"status":"ok","stageCount":1},"timeoutMs":180000}]}""");
        assertEquals(1, parsed.actionCount());
    }

    @Test
    void admitsOneExactReadOnlyAftermathDiagnosticToTheVisibleClient() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"aftermath",
                "id":"cause:development-settlement-assault-epoch-3-attacker-bioform-east-3",
                "expect":{"status":"ok","terminal":false},"timeoutMs":120000}]}""");
        assertEquals(1, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"inspect","view":"aftermath","id":""}]}"""));
    }

    @Test
    void permitsOnlyUniqueBoundedCausalMilestoneLabelsOnReadOnlyEvidenceActions() {
        assertEquals(2, FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[
                {"type":"inspect","view":"reference_container","id":"f02b","causalMilestone":"active_admission"},
                {"type":"wait_until_diagnostic","view":"hive","id":"hive:frontier","expect":{"growthJobs":0},"timeoutMs":180000,"causalMilestone":"cold_effect_confirmed"}]}""").actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[
                {"type":"inspect","view":"reference_container","id":"f02b","causalMilestone":"same"},
                {"type":"inspect","view":"reference_container","id":"f02b","causalMilestone":"same"}]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"setup":[{"type":"inspect","view":"reference_container","id":"f02b","causalMilestone":"same"}],"actions":[
                {"type":"inspect","view":"reference_container","id":"f02b","causalMilestone":"same"}]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"inspect","view":"reference_container","id":"f02b","causalMilestone":"Wrong Subject"}]}"""));
    }

    @Test
    void acceptsTheRegisteredProcessDiagnosticThroughTheProductionVocabulary() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"process","id":"job:site-harvest-1-wheat-field-1",
                "expect":{"identity":{"job":"job:site-harvest-1-wheat-field-1"}},"timeoutMs":180000}]}""");
        assertEquals(1, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"unregistered_process","id":"job:site-harvest-1-wheat-field-1",
                "expect":{"status":"ok"},"timeoutMs":180000}]}"""));
    }

    @Test
    void acceptsOneNamedHiveDiagnosticWithoutGrantingMutationAuthority() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"hive","id":"hive:frontier",
                "expect":{"addedOrgans":1},"timeoutMs":180000}]}""");
        assertEquals(1, parsed.actionCount());
    }

    @Test
    void acceptsOneReadOnlyExactHiveNutrientTransferDiagnostic() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"hive_transfer",
                "id":"transfer:hive-nutrient-task-development-hive-nutrient-transfer",
                "expect":{"phase":"IN_TRANSIT","cursor":0},"timeoutMs":180000}]}""");
        assertEquals(1, parsed.actionCount());
    }

    @Test
    void acceptsOneReadOnlyExactHiveMobilizationDiagnostic() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"inspect","view":"hive_mobilization",
                "id":"mobilization:development-hive-mobilization"}]}""");
        assertEquals(1, parsed.actionCount());
    }

    @Test
    void acceptsOneReadOnlyExactResidentTransitDiagnostic() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"transit","id":"resident:1-1",
                "expect":{"journeyStatus":"EN_ROUTE"},"timeoutMs":180000}]}""");
        assertEquals(1, parsed.actionCount());
    }

    @Test
    void acceptsOneReadOnlyExactMedicalTreatmentDiagnostic() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_diagnostic","view":"medical","id":"medical:1-1",
                "expect":{"medicalStatus":"COMPLETED"},"timeoutMs":180000}]}""");
        assertEquals(1, parsed.actionCount());
    }

    @Test
    void acceptsTheReadOnlyTerminalHarvestBodyAsAnOrdinaryLookAnchor() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"look","position":{"diagnostic":{"view":"site","id":"site:7-wheat-field",
                "field":"terminalHarvest.terminalBody"}}}]}""");
        assertEquals(1, parsed.actionCount());
    }

    @Test
    void acceptsOnlyBoundedWholeTickFastForwardActions() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"fast_forward","ticks":24000,"timeoutMs":180000}]}""");
        assertEquals(1, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"fast_forward","ticks":24001,"timeoutMs":180000}]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"fast_forward","ticks":1.5,"timeoutMs":180000}]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"fast_forward","ticks":24000}]}"""));
    }

    @Test
    void acceptsOnlyBoundedPositiveAbsoluteFastForwardTargets() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"fast_forward_to_instant","targetInstant":24623,"timeoutMs":180000}]}""");
        assertEquals(1, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"fast_forward_to_instant","targetInstant":0,"timeoutMs":180000}]}"""));
    }

    @Test
    void acceptsOnlyParameterlessAbsoluteFastForwardHoldRelease() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"release_fast_forward_hold"}]}""");
        assertEquals(1, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"release_fast_forward_hold","targetInstant":1}]}"""));
    }

    @Test
    void requiresAllCanonicalIdentitiesForADomainHarvestResult() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_harvest_result","siteId":"site:1-wheat-field",
                "intentId":"intent:site-harvest-1-wheat-field-1","itemId":"item:site-harvest-1-wheat-field-1-wheat","timeoutMs":180000}]}""");
        assertEquals(1, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_harvest_result","siteId":"site:1-wheat-field",
                "intentId":"intent:site-harvest-1-wheat-field-1","timeoutMs":180000}]}"""));
    }

    @Test
    void admitsOnlyABoundedDynamicHarvestSemanticOracle() {
        assertEquals(1, FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"observe_harvest_semantics","siteId":"site:7-wheat-field",
                "durationTicks":600,"sampleEveryTicks":5,"maxCanonicalStallTicks":300,"timeoutMs":60000}]}""").actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"observe_harvest_semantics","siteId":"site:7-wheat-field",
                "durationTicks":600,"sampleEveryTicks":5,"maxCanonicalStallTicks":19,"timeoutMs":60000}]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"observe_harvest_semantics","siteId":"site:7-wheat-field",
                "durationTicks":600,"sampleEveryTicks":5,"maxCanonicalStallTicks":300,"timeoutMs":600001}]}"""));
    }

    @Test
    void acceptsBoundedOrdinaryPlayerChunkVisitsAndSemanticCameraEvidence() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"setup":[{"type":"visit","dimension":"pale_mirror:frontier_graybox",
                "position":{"x":1,"y":65,"z":2},"settleMs":1000}],"actions":[
                {"type":"assert_visible_block","position":{"x":1,"y":64,"z":2},"timeoutMs":10000},
                {"type":"assert_visible_board","text":"WHEAT FIELD","position":{"x":4,"y":67,"z":5},
                "radius":3,"maxDistance":64,"maxAngleDeg":50,"timeoutMs":30000}]}""");
        assertEquals(1, parsed.setupCount());
        assertEquals(2, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"setup":[{"type":"visit","dimension":"bad_dimension",
                "position":{"x":1,"y":65,"z":2},"settleMs":1000}],"actions":[]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"assert_visible_board","text":"WHEAT FIELD",
                "position":{"x":4,"y":67,"z":5},"maxDistance":129,"timeoutMs":30000}]}"""));
    }

    @Test
    void demandHandshakeVisitsRequireAZeroSettleAndExactImmutableIds() {
        assertEquals(1, FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"visit","dimension":"pale_mirror:frontier_graybox",
                "position":{"x":-360,"y":65,"z":-352},"settleMs":0,
                "demandHandshake":{"request":"settlement-assault-visit","assault":"assault:development-settlement-assault","handoff":{"x":-360,"y":64,"z":-340}}}]}""").actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"visit","dimension":"pale_mirror:frontier_graybox",
                "position":{"x":-360,"y":65,"z":-352},"settleMs":1,
                "demandHandshake":{"request":"settlement-assault-visit","assault":"assault:development-settlement-assault","handoff":{"x":-360,"y":64,"z":-340}}}]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"visit","dimension":"pale_mirror:frontier_graybox",
                "position":{"x":-360,"y":65,"z":-352},"settleMs":0,
                "demandHandshake":{"request":"settlement-assault-visit","assault":"assault:foreign","handoff":{"x":-360,"y":64,"z":-340},"extra":true}}]}"""));
    }

    @Test
    void acceptsOnlyThePublishedProcessCursorAsAnOrdinaryVisitAnchor() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"visit","dimension":"pale_mirror:frontier_graybox",
                "position":{"diagnostic":{"view":"process","id":"job:site-harvest-1-wheat-field-1","field":"cursor.retainedBody"}},"settleMs":1000}]}""");
        assertEquals(1, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"visit","dimension":"pale_mirror:frontier_graybox",
                "position":{"diagnostic":{"view":"process","id":"job:site-harvest-1-wheat-field-1","field":"cursor.actorBody"}},"settleMs":1000}]}"""));
    }

    @Test
    void acceptsAReadOnlyNamedSiteAnchorForOrdinaryPlayerIntervention() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[
                {"type":"break","position":{"diagnostic":{"view":"site","id":"site:1-wheat-field","field":"lastCrop"}}}]}""");
        assertEquals(1, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"break","position":{"diagnostic":{"view":"site","id":"site:1-wheat-field","field":"unpublished"}}}]}"""));
    }

    @Test
    void dynamicVisitAnchorUsesTheBoundedVisitTimeoutWhenNoActionTimeoutExists() {
        assertEquals(120_000L, FrontierV3TestPilotTimeouts.resolutionTimeoutMillis(JsonParser.parseString("""
                {"type":"visit","dimension":"pale_mirror:frontier_graybox","position":{"x":1,"y":65,"z":2},"settleMs":1000}
                """).getAsJsonObject()));
    }

    @Test
    void acceptsSemanticCameraTargetsInEitherSupportedForm() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[
                {"type":"look","position":{"x":1,"y":64,"z":2}},
                {"type":"look","at":{"x":3,"y":65,"z":4}}]}""");
        assertEquals(2, parsed.actionCount());
    }

    @Test
    void permitsOnlyNamedImmutableDiagnosticAnchorsForPresentationAndContainerOpening() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[
                {"type":"wait_until_block","position":{"diagnostic":{"view":"site","id":"site:1-wheat-field","field":"firstCrop"}},"block":"minecraft:wheat","timeoutMs":10000},
                {"type":"look","at":{"diagnostic":{"view":"site","id":"site:1-wheat-field","field":"firstCrop"}}},
                {"type":"assert_visible_board","text":"WHEAT FIELD","position":{"diagnostic":{"view":"site","id":"site:1-wheat-field","field":"boardPosition"}},"timeoutMs":10000},
                {"type":"assert_visible_block","position":{"diagnostic":{"view":"site","id":"site:1-wheat-field","field":"firstCrop"}},"timeoutMs":10000},
                {"type":"open_container","position":{"diagnostic":{"view":"container","id":"container:1-depot","field":"position"}},"timeoutMs":10000},
                {"type":"look","at":{"diagnostic":{"view":"scene","id":"job:production-example","field":"productionCurrent"}}},
                {"type":"assert_visible_block","position":{"diagnostic":{"view":"settlement","id":"settlement:1","field":"farmAnchor"}},"timeoutMs":10000},
                {"type":"look","at":{"diagnostic":{"view":"settlement","id":"settlement:1","field":"routeSurface"}}},
                {"type":"look","at":{"diagnostic":{"view":"settlement","id":"settlement:1","field":"layout.facilities.KITCHEN.entrance"}}}]}""");
        assertEquals(9, parsed.actionCount());
        var landmarks = JsonParser.parseString("""
                {"layout":{"facilities":{"KITCHEN":{"entrance":{"x":1,"y":64,"z":2}}}}}
                """).getAsJsonObject();
        assertEquals(64, FrontierV3ResourceSiteFacilityProbe.anchor(landmarks,
                "layout.facilities.KITCHEN.entrance").get("y").getAsInt());
        assertNull(FrontierV3ResourceSiteFacilityProbe.anchor(landmarks,
                "layout.facilities.KITCHEN.unpublished"));
        FrontierV3TestPilotScenario.Parsed intervention = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"break","position":{"diagnostic":{"view":"site","id":"site:1-wheat-field","field":"firstCrop"}}}]}""");
        assertEquals(1, intervention.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"break","position":{"diagnostic":{"view":"site","id":"site:1-wheat-field","field":"unpublished"}}}]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"look","at":{"diagnostic":{"view":"settlement","id":"settlement:1","field":"globalRoute"}}}]}"""));
    }

    @Test
    void permitsOnlyBoundedLocalNamedEntityCameraTargets() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"look_nearest_entity","entityType":"minecraft:zombie",
                "nameContains":"HIVE","maxDistance":128,"timeoutMs":30000}]}""");
        assertEquals(1, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"look_nearest_entity","entityType":"minecraft:zombie",
                "nameContains":"HIVE","maxDistance":129,"timeoutMs":30000}]}"""));
    }


    @Test
    void permitsOneBoundedOrdinaryBlockPlacementWithoutWorldCommandAuthority() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"place","position":{"x":1,"y":65,"z":2},
                "item":"minecraft:gray_concrete","timeoutMs":10000}]}""");
        assertEquals(1, parsed.actionCount());
        for (String crop : java.util.List.of("firstCrop", "lastCrop")) {
            assertEquals(1, FrontierV3TestPilotScenario.parse("""
                    {"schema":1,"actions":[{"type":"place","position":{"diagnostic":{
                    "view":"site","id":"site:1-wheat-field","field":"%s"}},
                    "item":"minecraft:stone","timeoutMs":10000}]}
                    """.formatted(crop)).actionCount());
        }
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"place","position":{"diagnostic":{
                "view":"site","id":"site:1-wheat-field","field":"cropSlots"}},
                "item":"minecraft:stone","timeoutMs":10000}]}
                """));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"place","position":{"x":1,"y":65,"z":2},
                "item":"gray_concrete","timeoutMs":10000}]}"""));
    }

    @Test
    void permitsAnOrdinaryPlayerToObserveAndBlockOnlyThePublishedRoutePatrolNextBody() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[
                {"type":"look","at":{"diagnostic":{"view":"scene","id":"task:development-route-patrol","field":"patrolNextBody"}}},
                {"type":"place","position":{"diagnostic":{"view":"scene","id":"task:development-route-patrol","field":"patrolNextBody"}},
                "item":"minecraft:stone","timeoutMs":10000}]}""");
        assertEquals(2, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"place","position":{"diagnostic":{"view":"scene","id":"task:development-route-patrol","field":"patrolCurrent"}},
                "item":"minecraft:stone","timeoutMs":10000}]}"""));
    }

    @Test
    void permitsOnlyBoundedOrdinaryV3BoardInteractionWithAVisibleCardReceipt() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"interact_board","text":"WHEAT FIELD","title":"Northwatch",
                "position":{"x":4,"y":67,"z":5},"radius":3,"maxDistance":64,"maxAngleDeg":50,"timeoutMs":30000}]}""");
        assertEquals(1, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"interact_board","text":"WHEAT FIELD",
                "position":{"x":4,"y":67,"z":5},"timeoutMs":30000}]}"""));
    }

    @Test
    void acceptsOnlyBoundedOrdinaryContainerActionsAndReadOnlyIngressWaits() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[
                {"type":"open_container","position":{"x":1,"y":64,"z":2},"timeoutMs":10000},
                {"type":"quick_move_from_inventory","item":"minecraft:glowstone_dust","count":1,"timeoutMs":10000},
                {"type":"quick_move_from_container","item":"minecraft:wheat","count":64,"timeoutMs":10000},
                {"type":"split_move_from_container","item":"minecraft:wheat","sourceCount":64,"movedCount":32,"timeoutMs":10000},
                {"type":"wait_until_container_item","containerId":"container:4-depot","item":"minecraft:glowstone_dust","count":1,"slot":0,"timeoutMs":30000}]}""");
        assertEquals(5, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"quick_move_from_inventory","item":"minecraft:glowstone_dust","count":65,"timeoutMs":10000}]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"quick_move_from_container","item":"minecraft:wheat","count":0,"timeoutMs":10000}]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"split_move_from_container","item":"minecraft:wheat","sourceCount":64,"movedCount":64,"timeoutMs":10000}]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"open_container","position":{"diagnostic":{"view":"container","id":"container:1-depot","field":"slots"}},"timeoutMs":10000}]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"wait_until_container_item","containerId":"depot:4","item":"minecraft:glowstone_dust","count":1,"timeoutMs":30000}]}"""));
    }

    @Test
    void permitsATypeBoundedOrdinaryEntityInteractionWithoutEntityIdentityAuthority() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"interact_nearest_entity","entityType":"minecraft:chest_minecart",
                "maxDistance":16,"timeoutMs":30000}]}""");
        assertEquals(1, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"interact_nearest_entity","entityType":"minecraft:chest_minecart",
                "maxDistance":65,"timeoutMs":30000}]}"""));
    }

    @Test
    void permitsBoundedOrdinaryAttacksWithoutEntityIdentityAuthority() {
        assertEquals(1, FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"attack_nearest_entity","entityType":"minecraft:villager",
                "maxDistance":4,"maxAttacks":1,"timeoutMs":30000,"requireDamage":true}]}""").actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"attack_nearest_entity","entityType":"minecraft:villager",
                "maxDistance":4,"maxAttacks":1,"timeoutMs":30000,"requireDamage":true,"requireRemoval":true}]}"""));
        String terminal = """
                {"schema":1,"actions":[{"type":"attack_nearest_entity","entityType":"minecraft:chest_minecart",
                "maxDistance":8,"maxAttacks":4,"timeoutMs":30000,"requireRemoval":true}]}""";
        assertEquals(1, FrontierV3TestPilotScenario.parse(terminal).actionCount());
        for (String invalid : java.util.List.of("\"true\"", "1", "null", "{}")) {
            assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse(
                    terminal.replace("\"requireRemoval\":true", "\"requireRemoval\":" + invalid)));
        }
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"attack_nearest_entity","entityType":"minecraft:villager",
                "nameContains":"ARMED DEFENDER","maxDistance":8,"maxAttacks":4,"timeoutMs":30000}]}""");
        assertEquals(1, parsed.actionCount());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"attack_nearest_entity","entityType":"minecraft:villager",
                "maxDistance":8,"maxAttacks":41,"timeoutMs":30000}]}"""));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3TestPilotScenario.parse("""
                {"schema":1,"actions":[{"type":"attack_nearest_entity","entityType":"minecraft:villager",
                "nameContains":"","maxDistance":8,"maxAttacks":4,"timeoutMs":30000}]}"""));
    }

    @Test
    void permitsTheReadOnlyTraversalFoundryFixtureGate() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"setup":[{"type":"assert_fixture","timeoutMs":30000,"checks":[
                {"view":"traversal_foundry","id":"compiled","expect":{"status":"ok","passed":true}}]}],"actions":[]}""");
        assertEquals(1, parsed.setupCount());
    }

    @Test
    void permitsTheReadOnlyHiveFoundryFixtureGate() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"setup":[{"type":"assert_fixture","timeoutMs":30000,"checks":[
                {"view":"hive_foundry","id":"compiled@organ:west-heart","expect":{"status":"ok","passed":true}}]}],"actions":[]}""");
        assertEquals(1, parsed.setupCount());
    }

    @Test
    void permitsTheReadOnlyDeclaredRouteTopologyFixtureGate() {
        FrontierV3TestPilotScenario.Parsed parsed = FrontierV3TestPilotScenario.parse("""
                {"schema":1,"setup":[{"type":"assert_fixture","timeoutMs":30000,"checks":[
                {"view":"route_topology","id":"settlement:1","expect":{"status":"ok","gradedEdges":4}}]}],"actions":[]}""");
        assertEquals(1, parsed.setupCount());
    }
}
