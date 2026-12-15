package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.function.*;

/** Admission at a reached material receiver. Reads stay lazy and owned by the caller. */
final class FrontierV3ReceivingCapacity {
    private FrontierV3ReceivingCapacity() { }
    record Result(FrontierV3FollowingApproach.Readiness readiness, LogisticsReview.Receiving waiting) { }
    static Result decide(ResourceStockSource source, FungibleResourceLedger resources, ActorContainerItemOrder place,
            Supplier<Optional<ColdContainerCapacity>> capture, BooleanSupplier waitingForFuelCapacity) {
        if (source == null || source.phase() == ResourceStockSource.Phase.CONFLICT)
            return new Result(FrontierV3FollowingApproach.Readiness.UNAVAILABLE, LogisticsReview.Receiving.READY);
        if (source.phase() == ResourceStockSource.Phase.HOT)
            return new Result(FrontierV3FollowingApproach.Readiness.REACHABLE, LogisticsReview.Receiving.READY);
        if (!source.permitsCold()) return new Result(FrontierV3FollowingApproach.Readiness.WAITING, LogisticsReview.Receiving.SOURCE_PUBLICATION);
        var capacity = capture.get();
        if (capacity.isEmpty()) return new Result(FrontierV3FollowingApproach.Readiness.WAITING, LogisticsReview.Receiving.SOURCE_PUBLICATION);
        var portion = (ActorContainerItemOrder.Portion.Fungible) place.portion();
        var receiver = (ResourceCustody.Container) portion.destinationCustody();
        if (capacity.orElseThrow().remaining(resources, receiver, portion.itemKind()) >= portion.quantity())
            return new Result(FrontierV3FollowingApproach.Readiness.REACHABLE, LogisticsReview.Receiving.READY);
        if (waitingForFuelCapacity.getAsBoolean())
            return new Result(FrontierV3FollowingApproach.Readiness.WAITING, LogisticsReview.Receiving.CAPACITY);
        return new Result(FrontierV3FollowingApproach.Readiness.UNAVAILABLE, LogisticsReview.Receiving.READY);
    }
}
