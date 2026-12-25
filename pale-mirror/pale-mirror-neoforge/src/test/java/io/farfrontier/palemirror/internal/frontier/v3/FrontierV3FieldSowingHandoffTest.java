package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3FieldSowingHandoffTest {
    @Test void timelySowerLeavesAnEquippedWorkerARealWorkInterval() {
        assertTrue(FrontierV3OwnedFieldWork.worthwhileSowingHandoff(20, 75, 70, 25));
        assertTrue(FrontierV3OwnedFieldWork.worthwhileSowingHandoff(75, 75, 75, 75));
        assertFalse(FrontierV3OwnedFieldWork.worthwhileSowingHandoff(76, 75, 75, 25));
        assertFalse(FrontierV3OwnedFieldWork.worthwhileSowingHandoff(30, 75, 121, 25));
        assertFalse(FrontierV3OwnedFieldWork.worthwhileSowingHandoff(20, 75, 70, 76));
    }

    @Test void aPartialRouteDoesNotPromiseTimelySowing() {
        var origin = SurfaceAnchor.at(0, 63, 0);
        var middle = origin.offset(1, 0, 0);
        var destination = middle.offset(1, 0, 0);
        var full = new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, List.of(origin, middle, destination), 2, 1, "found",
                Optional.empty(), Set.of(), Optional.of(destination));
        var segment = new PedestrianRouteResult(PedestrianRouteResult.Status.SEGMENT_READY, List.of(origin, middle), 1, 1, "segment",
                Optional.empty(), Set.of(), Optional.of(destination));
        assertEquals(OptionalLong.of(8), FrontierV3OwnedFieldWork.sowingApproachTicks(full, destination, 4));
        assertEquals(OptionalLong.empty(), FrontierV3OwnedFieldWork.sowingApproachTicks(segment, destination, 4));
    }
}
