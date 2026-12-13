package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ReviewContinuationTest {
    private static final CanonicalOwnerId STOCK = new CanonicalOwnerId(new WorldId("test:review"),
            CanonicalOwnerId.Kind.RESOURCE_CUSTODY, new SubjectId("settlement:test"));
    private static OwnerWait condition(long version, OptionalLong at, long since) {
        return new OwnerWait(new OwnerReviewDependency(new OwnerVersionDependency(Map.of(STOCK, version)), at),
                OwnerWait.ExpectedResult.PUBLICATION_OR_DEADLINE, "REVIEW", since);
    }
    @Test void unrelatedStockPublicationsCannotSatisfyTheExactResultButConsumerRefusalStillResumes() {
        var due = new FrontierV3DueQueue<String>(Comparator.naturalOrder());
        var transitions = new ArrayList<String>();
        var slot = new FrontierV3ReviewContinuation<>("station", List.of(due), (wait, phase) -> transitions.add(phase));
        var station = new CanonicalOwnerId(STOCK.world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:test"));
        var versions = new HashMap<>(Map.of(STOCK, 1L, station, 4L));
        var exact = new OwnerOperationDependency(STOCK, new OwnerOperationId(station, OwnerOperationId.Kind.RESOURCE_STATION_USE, 5));
        var dependency = new OwnerResultDependency(exact, new OwnerVersionDependency(Map.of(station, 4L)));
        var condition = new OwnerWait(dependency, OwnerWait.ExpectedResult.EFFECT_TERMINAL, "STATION_EFFECT_RESULT", 10);
        var applied = new java.util.concurrent.atomic.AtomicBoolean();
        slot.arm(condition, applied::get);
        versions.put(STOCK, 2L);
        assertFalse(slot.publicationChanged(STOCK, versions::get)); assertFalse(slot.ready(100, versions::get));
        versions.put(station, 5L); // exact owner refusal/cancellation; stock need not change
        assertTrue(slot.publicationChanged(station, versions::get)); assertTrue(slot.ready(100, versions::get));
        slot.consume(); versions.put(station, 4L); applied.set(true); // result arrives before registration
        slot.arm(condition, applied::get);
        assertTrue(slot.ready(100, versions::get)); assertTrue(slot.publicationChanged(STOCK, versions::get));
        assertTrue(due.deadline("station").isEmpty(), "an exact stock result needs no overdue clock polling");
        assertTrue(transitions.containsAll(List.of("ARMED", "RECONSIDERATION_READY", "RESULT_READY", "CLEARED")));
        var failingObserver = new FrontierV3ReviewContinuation<>("other", List.of(due), (wait, phase) -> { throw new IllegalStateException("diagnostic unavailable"); });
        assertDoesNotThrow(() -> failingObserver.arm(condition, applied::get));
        assertTrue(failingObserver.ready(100, versions::get), "diagnosis failure cannot park ready execution");
        assertDoesNotThrow(() -> { failingObserver.consume(); });
    }
    @Test void publicationOnlyReplacementRemovesOverdueClocksInBothIndexesWithoutBlockingAnotherConsumer() {
        var nativeDue = new FrontierV3DueQueue<String>(Comparator.naturalOrder());
        var ownerDue = new FrontierV3DueQueue<String>(Comparator.naturalOrder());
        var review = new FrontierV3ReviewContinuation<>("station", List.of(nativeDue, ownerDue));
        var versions = new HashMap<>(Map.of(STOCK, 1L));
        review.arm(condition(1, OptionalLong.of(4), 0));
        nativeDue.schedule("other", 5); ownerDue.schedule("other", 5);
        review.arm(condition(1, OptionalLong.empty(), 7));
        review.schedule();
        assertTrue(nativeDue.deadline("station").isEmpty()); assertTrue(ownerDue.deadline("station").isEmpty());
        assertEquals(Optional.of("other"), nativeDue.poll(20)); assertEquals(Optional.of("other"), ownerDue.poll(20));
        assertFalse(review.ready(20, versions::get));
        review.arm(condition(1, OptionalLong.empty(), 20));
        assertEquals(7, review.observation().orElseThrow().sinceTick(), "ordinary service cannot reset the same wait's age");
        versions.put(STOCK, 2L);
        assertTrue(review.publicationChanged(STOCK, versions::get)); assertTrue(review.ready(20, versions::get));
        review.consume(); assertTrue(review.observation().isEmpty());
    }
    @Test void earlyContactDeadlineAndPublicationBeforeArmingBothResumeWithoutAbsorbingTheEvent() {
        var nativeDue = new FrontierV3DueQueue<String>(Comparator.naturalOrder());
        var ownerDue = new FrontierV3DueQueue<String>(Comparator.naturalOrder());
        var review = new FrontierV3ReviewContinuation<>("station", List.of(nativeDue, ownerDue));
        var versions = new HashMap<>(Map.of(STOCK, 1L));
        review.arm(condition(1, OptionalLong.of(50), 0));
        review.arm(condition(1, OptionalLong.of(8), 5));
        assertFalse(review.ready(7, versions::get)); assertTrue(review.ready(8, versions::get));
        assertEquals(Optional.of("station"), nativeDue.poll(8)); assertEquals(Optional.of("station"), ownerDue.poll(8));
        review.consume();
        var captured = condition(1, OptionalLong.empty(), 9);
        versions.put(STOCK, 2L); // arrives after the source read, before registration
        review.arm(captured);
        assertTrue(review.ready(9, versions::get));
        assertEquals(1L, ((OwnerReviewDependency) review.observation().orElseThrow().dependency()).publications().observed().get(STOCK));
    }
}
