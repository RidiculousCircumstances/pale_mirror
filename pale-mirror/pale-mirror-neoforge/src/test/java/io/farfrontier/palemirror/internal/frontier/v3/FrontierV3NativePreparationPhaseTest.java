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
    @Test void lateReadyContactResumesThroughCpuSlicesWithoutPublishingAnEmptyReplacementWait() throws Exception {
        var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, new SubjectId("settlement:late-contact"));
        var key = new PedestrianPreparationWaitIndex.Key(owner, new CommandId("test:late-contact"));
        var ground = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 16, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor point) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 1);
        var candidates = new PedestrianRouteCandidates<Long>(6, 2);
        java.util.function.LongFunction<Optional<PedestrianRouteCandidates.Choice<Long>>> describe = index -> Optional.of(
                new PedestrianRouteCandidates.Choice<>(index, PedestrianRouteRequest.of(ground, start, SurfaceAnchor.at((int) index + 2, 63, 1))));
        var pending = new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "pending");
        var initial = PedestrianRoutePlanning.prepare((geometry, from, to) -> pending,
                () -> candidates.advance(describe, PreparationSliceBudget.bounded(6)));
        assertEquals(2, initial.observation().requests().size());
        var waits = new PedestrianPreparationWaitIndex(); waits.retain(key, initial);
        candidates.refreshDescriptions();
        PedestrianRoutePlanner fresh = (geometry, from, to) -> to.x() == 6 ? new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND,
                java.util.stream.IntStream.rangeClosed(from.x(), to.x()).mapToObj(x -> SurfaceAnchor.at(x, 63, 1)).toList(), 1, 1, "ready") : pending;
        var yields = new AtomicInteger();
        try (var runtime = new FrontierV3ResidentCalculations("late-contact", 1)) {
            PedestrianRoutePlanning.Prepared<Optional<Optional<PedestrianRouteCandidates.Selected<Long>>>> completed = null;
            for (int turn = 0; turn < 12; turn++) {
                completed = runtime.prepareOwnerSlices(owner, ScheduledExecutionUrgency.ORDINARY, () -> {
                    var step = FrontierV3ResidentNavigation.captureStep(fresh, waits.reads(key),
                            () -> candidates.advance(describe, PreparationSliceBudget.bounded(1)));
                    if (step.isEmpty()) yields.incrementAndGet();
                    return step;
                }).orElseThrow().get(3, TimeUnit.SECONDS);
                if (completed.observation().result().isPresent()) break;
                assertFalse(completed.observation().awaitsDependency(), "publication cannot park unfinished discovery");
                assertTrue(waits.retain(key, completed).isEmpty(), "the current acquired window stays subscribed");
            }
            assertEquals(4L, completed.observation().result().orElseThrow().orElseThrow().value());
            assertTrue(yields.get() > 0, "discovery cooperatively resumes rather than parking on the original searches");
            assertEquals(initial.observation().requests(), waits.requests(key), "no intermediate envelope cancels retained searches");
            assertTrue(completed.observation().requests().isEmpty(), "a selected ready route acquires no unused work");
        }
    }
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
        var waits = new PedestrianPreparationWaitIndex();
        try (var runtime = new FrontierV3ResidentCalculations("phase-test", 1)) {
            waits.retain(key, PedestrianRoutePlanning.prepare(view,
                    () -> PedestrianRoutePlanning.query(ground, first.start(), first.target())));
            var basis = waits.reads(key);
            var phase = runtime.prepareOwnerSlices(owner, ScheduledExecutionUrgency.ORDINARY,
                    () -> PedestrianRoutePlanning.completedStep(PedestrianRoutePlanning.prepare(view, basis, () -> {
                        cursor.incrementAndGet(); PedestrianRoutePlanning.retireCompletedReadPhase(); return Optional.<Integer>empty();
                    }))).orElseThrow().get(3, TimeUnit.SECONDS);
            assertTrue(phase.observation().result().isEmpty()); assertTrue(phase.observation().requests().isEmpty());
            assertEquals(1, cursor.get(), "the intermediate future must complete before replaying this advanced cursor");
            // Delivery after capture must survive the retirement of the older prefix.
            waits.retain(key, PedestrianRoutePlanning.prepare(view, basis,
                    () -> PedestrianRoutePlanning.query(ground, next.start(), next.target())));
            waits.retain(key, phase);
            var adopted = waits.reads(key);
            assertFalse(adopted.holdsReadFor(first)); assertTrue(adopted.holdsReadFor(next));
            assertFalse(waits.ready(key), "CPU progress must not invent an external route completion");
            var completed = runtime.prepareOwnerSlices(owner, ScheduledExecutionUrgency.ORDINARY,
                    () -> FrontierV3ResidentNavigation.captureStep(view, adopted, () -> Optional.of(cursor.incrementAndGet())))
                    .orElseThrow().get(3, TimeUnit.SECONDS);
            assertEquals(Optional.of(2), completed.observation().result());
            assertTrue(FrontierV3ResidentNavigation.<Integer>captureStep(view, adopted, Optional::empty).isEmpty(), "an ordinary CPU yield stays local");
        } finally { waits.remove(key); }
        assertTrue(waits.reads(key).completedReads().isEmpty());
    }
}
