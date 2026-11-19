package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResidentBehaviour;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3BehaviourDeliveryTest {
    @Test void expiredAskIsUnknownAndDoesNotClaimThatTheOwnerRejectedTheReview() {
        var failed = CompletableFuture.<PersistentResidentBehaviour.Receipt>failedFuture(new TimeoutException("journal reply late"));
        assertTrue(FrontierV3OwnedResidentBehaviour.reviewReceipt(failed).isEmpty());
    }
    @Test void ownerFailureIsNotHiddenAsTransientDeliveryLoss() {
        var failure = new IllegalStateException("invalid canonical state");
        var failed = CompletableFuture.<PersistentResidentBehaviour.Receipt>failedFuture(failure);
        assertSame(failure, assertThrows(CompletionException.class, () -> FrontierV3OwnedResidentBehaviour.reviewReceipt(failed)).getCause());
    }
}
