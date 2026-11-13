package io.farfrontier.palemirror.internal.frontier.v3.client;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FrontierV3PilotVisitTargetTest {
    @Test
    void publicApproachSurfaceBecomesAStandingBodyButActorPositionsRemainBodies() {
        var declaration=com.google.gson.JsonParser.parseString("""
                {"diagnostic":{"view":"settlement","id":"settlement:1","field":"routeSurface"}}
                """).getAsJsonObject();
        var support=new BlockPos(12,64,17);
        assertEquals(support.above(),FrontierV3PilotSemanticAnchors.visitTarget(declaration,Vec3.atLowerCornerOf(support)).teleportAnchor());
        declaration.getAsJsonObject("diagnostic").addProperty("field","firstGuardPosition");
        assertEquals(support,FrontierV3PilotSemanticAnchors.visitTarget(declaration,Vec3.atLowerCornerOf(support)).teleportAnchor());
    }
    @Test
    void nativeItemPointRetainsFractionsThroughDiagnosticResolutionAndTeleportWithoutFalseCellArrival() {
        var declaration=com.google.gson.JsonParser.parseString("""
                {"diagnostic":{"view":"actor","id":"resident:1-10","field":"equipmentCustodyPosition"}}
                """).getAsJsonObject();
        var observed=com.google.gson.JsonParser.parseString("""
                {"x":-1562.9893078056411,"y":64,"z":-1359.101122571019}
                """).getAsJsonObject();
        var point=FrontierV3PilotSemanticAnchors.coordinates(observed);
        var target=FrontierV3PilotSemanticAnchors.visitTarget(declaration,point);
        assertEquals(new BlockPos(-1563,64,-1360),target.teleportAnchor());
        assertEquals("execute as PMTestPilot in pale_mirror:frontier_graybox run tp @s -1562.9893078056411 64.0 -1359.101122571019",
                FrontierV3TestPilotClient.crossDimensionVisitCommand("PMTestPilot","pale_mirror:frontier_graybox",target));
        assertTrue(target.exactPointReached(point));
        assertFalse(target.exactPointReached(Vec3.atBottomCenterOf(target.teleportAnchor())),
                "being in the same block does not establish arrival at the declared native point");
        assertFalse(target.exactPointReached(new Vec3(-1561.5,64,-1358.5)),"R85's truncated and then centred destination missed the actual item");
        assertThrows(IllegalArgumentException.class,()->FrontierV3PilotVisitTarget.fromNativePoint(new Vec3(Double.NaN,64,1)));
    }
    @Test
    void semanticCropBodyRemainsTheDeclaredBodyAndOnlyNormalizesItsClientObservation() {
        BlockPos body = new BlockPos(144, 64, -6);

        FrontierV3PilotVisitTarget target = FrontierV3PilotVisitTarget.fromSemanticBody(body);

        assertEquals(body, target.teleportAnchor());
        assertEquals(body, target.expectedClientFeet());
        assertEquals(body, target.normalizeObservation(body.below(), body.below()),
                "the known reported-block quirk normalizes only with the canonical support proof");
        assertNotEquals(body, target.normalizeObservation(body.below(), body.below().below()),
                "a genuinely one-block-low body has a different support and must not be normalized");
    }

    @Test
    void alreadyFeetCoordinateNeverReceivesASyntheticSecondOffset() {
        BlockPos feet = new BlockPos(144, 63, -6);

        FrontierV3PilotVisitTarget target = FrontierV3PilotVisitTarget.fromClientFeet(feet);

        assertEquals(feet, target.teleportAnchor());
        assertEquals(feet, target.expectedClientFeet());
        assertNotEquals(feet.below(), target.expectedClientFeet(), "an already-typed body is never shifted again");
    }
}
