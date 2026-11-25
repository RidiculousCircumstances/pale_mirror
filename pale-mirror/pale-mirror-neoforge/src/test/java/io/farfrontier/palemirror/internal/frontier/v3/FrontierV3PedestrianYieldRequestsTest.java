package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3PedestrianYieldRequestsTest {
    @Test void dependencyLineageRejectsCyclesDuplicatesAndExcessDepth() {
        var a = new UUID(0, 1); var b = new UUID(0, 2); var c = new UUID(0, 3);
        assertTrue(FrontierV3PedestrianYieldRequests.canAppend(java.util.List.of(a, b), c));
        assertFalse(FrontierV3PedestrianYieldRequests.canAppend(java.util.List.of(a, b), a));
        assertFalse(FrontierV3PedestrianYieldRequests.canAppend(java.util.List.of(a, a), c));
        var full = java.util.stream.IntStream.range(0, FrontierV3PedestrianYieldRequests.MAX_CHAIN)
                .mapToObj(i -> new UUID(0, i)).toList();
        assertFalse(FrontierV3PedestrianYieldRequests.canAppend(full, new UUID(0, 100)));
    }
    @Test void reciprocalRequestsElectExactlyOneYielderWithoutRejectingAnUnopposedRequest() {
        UUID first = new UUID(0, 1), second = new UUID(0, 2);
        assertTrue(FrontierV3PedestrianYieldRequests.winsReciprocal(first, first, second, second, true));
        assertFalse(FrontierV3PedestrianYieldRequests.winsReciprocal(second, second, first, first, true));
        assertTrue(FrontierV3PedestrianYieldRequests.winsReciprocal(second, second, first, first, false));
    }
    @Test void delegatedClearanceKeepsTheRootPriorityEvenWhenChildIdsReverseTheElection() {
        UUID root = UUID.fromString("941022a1-9431-381b-a497-bb9d553971ac");
        UUID child = UUID.fromString("22340000-0000-0000-0000-000000000001");
        UUID other = UUID.fromString("b1640000-0000-0000-0000-000000000001");
        // The observed child loses on its own UUID, but its waiting root wins.
        assertFalse(FrontierV3PedestrianYieldRequests.winsReciprocal(child, child, other, other, true));
        assertTrue(FrontierV3PedestrianYieldRequests.winsReciprocal(root, child, other, other, true));
        assertFalse(FrontierV3PedestrianYieldRequests.winsReciprocal(other, other, root, child, true));
    }
    @Test void reciprocalSiblingsOfTheSameRootStillElectExactlyOneYielder() {
        UUID root = new UUID(0, 1), first = new UUID(0, 2), second = new UUID(0, 3);
        assertTrue(FrontierV3PedestrianYieldRequests.winsReciprocal(root, first, root, second, true));
        assertFalse(FrontierV3PedestrianYieldRequests.winsReciprocal(root, second, root, first, true));
    }
    @Test void courtesyRequestCannotAddressAnotherIncarnationOrAnAlreadyDepartedBody() {
        UUID entity = UUID.randomUUID();
        var identity = new ActorBodyId(new SubjectId("resident:7-6"), 1L);
        var bounds = new AABB(128.2, 64, 12.2, 128.8, 65.9, 12.8);
        var blocker = new FrontierV3PedestrianYieldRequests.Blocker(identity, entity, bounds);
        assertTrue(FrontierV3PedestrianYieldRequests.matches(blocker, entity, identity, bounds));
        assertFalse(FrontierV3PedestrianYieldRequests.matches(blocker, UUID.randomUUID(), identity, bounds));
        assertFalse(FrontierV3PedestrianYieldRequests.matches(blocker, entity,
                new ActorBodyId(identity.actorId(), 2L), bounds));
        assertFalse(FrontierV3PedestrianYieldRequests.matches(blocker, entity, identity, bounds.move(3, 0, 0)));
    }
}
