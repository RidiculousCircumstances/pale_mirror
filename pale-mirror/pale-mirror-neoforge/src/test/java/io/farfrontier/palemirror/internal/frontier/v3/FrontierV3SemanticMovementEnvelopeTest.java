package io.farfrontier.palemirror.internal.frontier.v3;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3SemanticMovementEnvelopeTest {
    @Test
    void exactLocalEnvelopePermitsOnlyTheInFlightSupportsOfItsOneRetainedFieldEdge() {
        SurfaceAnchor current = SurfaceAnchor.at(137, 63, -7);
        SurfaceAnchor next = SurfaceAnchor.at(137, 63, -6);
        assertTrue(FrontierV3SemanticMovement.withinRetainedEdgeEnvelope(new BlockPos(136, 63, -7), current, next),
                "the collision-authoritative neighbouring support is an explicit bounded in-flight latitude, not a new route");
        assertFalse(FrontierV3SemanticMovement.withinRetainedEdgeEnvelope(new BlockPos(135, 63, -7), current, next),
                "the field executor must still reject a body outside the canonical edge envelope");
    }
    @Test
    void completedCursorRetainsOnlyItsImmediatelyPrecedingEdgeUntilTheBodyReachesItsStation() {
        SurfaceAnchor previous = SurfaceAnchor.at(137, 63, -7);
        SurfaceAnchor current = SurfaceAnchor.at(137, 63, -6);
        assertTrue(FrontierV3SemanticMovement.withinRetainedEdgeEnvelope(new BlockPos(137, 63, -7), previous, current),
                "a just-committed cursor may still physically occupy its exact predecessor support for one local turn");
        assertFalse(FrontierV3SemanticMovement.withinRetainedEdgeEnvelope(new BlockPos(135, 63, -7), previous, current),
                "the post-checkpoint bridge remains confined to the same immutable predecessor/current edge");
    }
}
