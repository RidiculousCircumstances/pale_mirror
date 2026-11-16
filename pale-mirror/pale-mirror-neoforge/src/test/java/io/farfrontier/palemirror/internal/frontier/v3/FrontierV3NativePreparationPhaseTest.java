package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class FrontierV3NativePreparationPhaseTest {
    @Test void retirementOnlyCpuSlicePublishesWithoutWaitingAndKeepsLaterDeliveredFacts() throws Exception {
        var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, new SubjectId("settlement:phase-test"));
        var key = new PedestrianPreparationWaitIndex.Key(owner, new CommandId("test:phase-publication"));
        var ground = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 16, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor point) { return false; }
        };
        var first = PedestrianRouteRequest.of(ground, SurfaceAnchor.at(1, 63, 1), SurfaceAnchor.at(2, 63, 1));
        var next = PedestrianRouteRequest.of(ground, first.start(), SurfaceAnchor.at(3, 63, 1));
        PedestrianRoutePlanner view = (geometry, from, to) -> new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH, List.of(), 1, 1, "negative");
        var cursor = new AtomicInteger();
        try (var runtime = new FrontierV3ResidentCalculations("phase-test", 1)) {
            FrontierV3ResidentNavigation.retainNativeReads(key, PedestrianRoutePlanning.prepare(view,
                    () -> PedestrianRoutePlanning.query(ground, first.start(), first.target())));
            var basis = FrontierV3ResidentNavigation.nativeReads(key);
            var phase = runtime.prepareOwnerSlices(owner, ScheduledExecutionUrgency.ORDINARY,
                    () -> FrontierV3ResidentNavigation.<Integer>captureStep(view, basis, () -> {
                        cursor.incrementAndGet(); PedestrianRoutePlanning.retireCompletedReadPhase(); return Optional.empty();
                    })).orElseThrow().get(3, TimeUnit.SECONDS);
            assertTrue(phase.observation().result().isEmpty()); assertTrue(phase.observation().requests().isEmpty());
            assertEquals(1, cursor.get(), "the intermediate future must complete before replaying this advanced cursor");
            // Delivery after capture must survive the retirement of the older prefix.
            FrontierV3ResidentNavigation.retainNativeReads(key, PedestrianRoutePlanning.prepare(view, basis,
                    () -> PedestrianRoutePlanning.query(ground, next.start(), next.target())));
            FrontierV3ResidentNavigation.retainNativeReads(key, phase);
            var adopted = FrontierV3ResidentNavigation.nativeReads(key);
            assertFalse(adopted.holdsReadFor(first)); assertTrue(adopted.holdsReadFor(next));
            assertFalse(FrontierV3ResidentNavigation.nativeReady(key), "CPU progress must not invent an external route completion");
            var completed = runtime.prepareOwnerSlices(owner, ScheduledExecutionUrgency.ORDINARY,
                    () -> FrontierV3ResidentNavigation.captureStep(view, adopted, () -> Optional.of(cursor.incrementAndGet())))
                    .orElseThrow().get(3, TimeUnit.SECONDS);
            assertEquals(Optional.of(2), completed.observation().result());
            assertTrue(FrontierV3ResidentNavigation.<Integer>captureStep(view, adopted, Optional::empty).isEmpty(), "an ordinary CPU yield stays local");
        } finally { FrontierV3ResidentNavigation.releaseNative(key); }
        assertTrue(FrontierV3ResidentNavigation.nativeReads(key).completedReads().isEmpty());
    }
}
