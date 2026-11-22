package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Explicit operator preparation, never an economic decision or a resident meal.
 * The ordinary source loader later projects the reduced canonical contents. */
public record ResourceStockOperatorWithdrawal(CanonicalOwnerId target, OwnerOperationId operation,
        long expectedRevision, ResourceStockSource source, CustodyAccount expected,
        Map<SubjectId, Integer> lots) implements ResourceStockChange {
    public ResourceStockOperatorWithdrawal {
        Objects.requireNonNull(target); Objects.requireNonNull(operation);
        Objects.requireNonNull(source); Objects.requireNonNull(expected); lots = Map.copyOf(lots);
        if (target.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !operation.producer().equals(target)
                || operation.kind() != OwnerOperationId.Kind.RESOURCE_CONSUME || expectedRevision < 0
                || operation.sequence() != expectedRevision + 1 || !source.owner().equals(target)
                || !(expected.custody() instanceof ResourceCustody.Container container)
                || !container.containerId().equals(source.container()) || !source.permitsCold()
                || !expected.claimQuantities().isEmpty() || lots.isEmpty() || lots.size() > 64
                || lots.values().stream().anyMatch(q -> q < 1)
                || lots.entrySet().stream().anyMatch(e -> e.getValue() > expected.lotQuantities().getOrDefault(e.getKey(), 0)))
            throw new IllegalArgumentException("operator withdrawal needs its unclaimed detached source and exact quantity");
    }
    /** Resolve setup inputs on the resource owner's current state, not a delayed publication. */
    public static Optional<ResourceStockOperatorWithdrawal> prepare(ResourceStockState state, SubjectId container, String item, int count) {
        if (count < 1 || count > 4096) throw new IllegalArgumentException("operator quantity bound");
        var source = state.sources().containers().get(container);
        if (source == null || !source.permitsCold()) return Optional.empty();
        for (var account : state.resources().accounts().values().stream().filter(a -> a.custody() instanceof ResourceCustody.Container c
                && c.containerId().equals(container) && a.claimQuantities().isEmpty()).sorted(Comparator.comparing(CustodyAccount::id)).toList()) {
            var portions = new LinkedHashMap<SubjectId,Integer>(); int remaining = count;
            for (var id : account.lotQuantities().keySet().stream().sorted().toList()) {
                var lot = state.resources().lots().get(id);
                if (!lot.itemKind().equals(item) || !lot.economicOwnerId().equals(state.owner().subject())) continue;
                int take = Math.min(remaining,account.lotQuantities().get(id)); portions.put(id,take); remaining -= take;
                if (remaining == 0) break;
            }
            if (remaining != 0 || portions.size() > 64) continue;
            var event = new ResourceStockOperatorWithdrawal(state.owner(),new OwnerOperationId(state.owner(),OwnerOperationId.Kind.RESOURCE_CONSUME,state.revision()+1),
                    state.revision(),source,account,portions);
            if (event.current(state)) return Optional.of(event);
        }
        return Optional.empty();
    }
    public int quantity() { return lots.values().stream().reduce(0, Math::addExact); }
    public boolean current(ResourceStockState state) {
        var accounts = Set.of(expected.id());
        return state.owner().equals(target) && state.revision() == expectedRevision
                && source.equals(state.sources().containers().get(source.container()))
                && expected.equals(state.resources().accounts().get(expected.id()))
                && state.nativeEffects().available(accounts)
                && state.pending().values().stream().noneMatch(p -> !Collections.disjoint(p.request().accounts(), accounts))
                && lots.keySet().stream().allMatch(id -> state.resources().lots().get(id) != null
                    && state.resources().lots().get(id).economicOwnerId().equals(target.subject()));
    }
    public FungibleResourceLedger apply(ResourceStockState state) {
        if (!current(state)) throw new IllegalArgumentException("operator withdrawal has stale or busy stock");
        var ledger = state.resources(); var bindings = ledger.bindingsAtAccount(expected.id());
        if (!bindings.isEmpty()) ledger = ledger.releaseBindings(expected.id(), bindings.getFirst().authorityEpoch());
        return ledger.destroy(expected.id(), lots, Map.of());
    }
}
