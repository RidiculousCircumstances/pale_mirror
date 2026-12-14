package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import java.util.*;

/** An actual retained PLACE instruction, not a forecast delivery or another
 * inventory. Physical held quantity is always read from its current account. */
public record ProductionMaterialTransit(ActorExecutionId execution, ActorContainerItemOrder order) {
    public ProductionMaterialTransit {
        Objects.requireNonNull(execution); Objects.requireNonNull(order);
        if (!execution.actorId().equals(order.actorId()) || !execution.activityOwnerId().equals(order.ownerId())
                || order.direction() != ActorContainerItemOrder.Direction.PLACE
                || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible))
            throw new IllegalArgumentException("material transit lost its actual carrier/place instruction");
    }
    public ActorContainerItemOrder.Portion.Fungible portion() { return (ActorContainerItemOrder.Portion.Fungible) order.portion(); }
    public String continuationKey() { return "material-place:" + execution + "/" + order.goalOrdinal() + "/" + order.goalRevision(); }
    public int heldQuantity(FungibleResourceLedger resources, SubjectId home) {
        var portion = portion(); var account = resources.accounts().get(portion.sourceAccountId());
        if (account == null || !account.custody().equals(portion.sourceCustody())) return 0;
        var excluded = new HashMap<SubjectId, Integer>();
        account.lotQuantities().forEach((lot, held) -> {
            int other = held - Math.min(held, portion.lotQuantities().getOrDefault(lot, 0));
            if (other > 0) excluded.put(lot, other);
        });
        return FungibleResourceCustodySupport.unclaimedQuantity(resources, account.id(), home, portion.itemKind(), excluded);
    }
}
