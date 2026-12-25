package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** One consumer's latest continuation, not an inventory or an event history. */
public record ResourceConsumptionReceipt(ResourceConsumptionCommitment.Use use, Map<SubjectId, Integer> loadedAccounts,
        Map<SubjectId, SubjectId> reservations, Optional<Pending> pending) {
    public record Pending(ResourceConsumptionCommitment.Slice slice, ActorExecutionId execution, boolean applied) {
        public Pending { Objects.requireNonNull(slice); Objects.requireNonNull(execution); }
    }
    public ResourceConsumptionReceipt {
        Objects.requireNonNull(use); Objects.requireNonNull(pending); reservations = Map.copyOf(reservations); loadedAccounts = Map.copyOf(loadedAccounts);
        int loaded = loadedAccounts.values().stream().mapToInt(Integer::intValue).sum();
        if (loadedAccounts.size() > 4096 || loadedAccounts.values().stream().anyMatch(value -> value < 1 || value > 4096) || loaded < 0 || loaded > 4096 || reservations.size() > 4096 || pending.filter(value -> !value.slice().use().equals(use)
                || !value.execution().activityOwnerId().equals(use.id())
                || value.applied() && loaded < value.slice().quantity()
                || !value.applied() && loaded + value.slice().quantity() > 4096).isPresent())
            throw new IllegalArgumentException("consumer receipt lost its admitted portion");
    }
    public int loaded() { return loadedAccounts.values().stream().mapToInt(Integer::intValue).sum(); }
    public int covered() { return loaded() + pending.filter(value -> !value.applied()).map(value -> value.slice().quantity()).orElse(0); }
}
