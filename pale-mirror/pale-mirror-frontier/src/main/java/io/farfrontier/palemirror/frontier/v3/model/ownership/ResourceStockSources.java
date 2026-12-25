package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Container presentations and one latest handoff receipt per declared source. */
public record ResourceStockSources(Map<SubjectId, ResourceStockSource> containers,
        Map<SubjectId, ResourceStockSourceChange> receipts) {
    public ResourceStockSources {
        containers = Map.copyOf(containers); receipts = Map.copyOf(receipts);
        if (containers.size() > FungibleResourceLedger.MAX_ACCOUNTS || !containers.keySet().containsAll(receipts.keySet()))
            throw new IllegalArgumentException("source presentation directory exceeds its declared bounded sources");
        for (var entry : containers.entrySet()) if (!entry.getKey().equals(entry.getValue().container()))
            throw new IllegalArgumentException("source presentation key changed its container");
        var declared = containers;
        receipts.forEach((id, receipt) -> {
            if (!id.equals(receipt.expected().container()) || !receipt.target().equals(declared.get(id).owner()))
                throw new IllegalArgumentException("source handoff receipt names another declaration");
        });
    }
    public static ResourceStockSources fresh(Collection<ResourceStockSource> declarations) {
        var sources = new HashMap<SubjectId, ResourceStockSource>();
        for (var source : declarations) if (sources.putIfAbsent(source.container(), source) != null)
            throw new IllegalArgumentException("duplicate source presentation declaration");
        return new ResourceStockSources(sources, Map.of());
    }
    public boolean accepted(ResourceStockSourceChange change) {
        return change.equals(receipts.get(change.expected().container())) || change instanceof ResourceStockSourceChange.ColdHeld hold
                && Optional.ofNullable(containers.get(hold.expected().container())).flatMap(ResourceStockSource::coldLease).filter(lease -> lease.claim().equals(hold.claim())).isPresent();
    }
    public boolean hot(SubjectId container) {
        var source = containers.get(container); return source != null && source.phase() == ResourceStockSource.Phase.HOT;
    }
    public boolean cold(SubjectId container) {
        var source = containers.get(container); return source != null && source.permitsCold();
    }
    public record Transition(ResourceStockSources sources, FungibleResourceLedger resources) { }
    public Transition apply(ResourceStockState stock, ResourceStockSourceChange change) {
        var expected = change.expected(); var id = expected.container();
        if (!expected.equals(containers.get(id)) || !stock.owner().equals(expected.owner()))
            throw new IllegalArgumentException("source handoff has a stale or foreign presentation predecessor");
        var accounts = stock.resources().accounts().values().stream().filter(value -> value.custody() instanceof ResourceCustody.Container custody
                && custody.containerId().equals(id)).map(CustodyAccount::id).collect(java.util.stream.Collectors.toSet());
        if (!stock.nativeEffects().available(accounts) || stock.pending().values().stream().anyMatch(value -> !Collections.disjoint(accounts, value.request().accounts())))
            throw new IllegalArgumentException("source handoff must drain its admitted effects");
        var current = accounts.stream().flatMap(account -> stock.resources().bindingsAtAccount(account).stream())
                .sorted(Comparator.comparing(PhysicalStackBinding::id)).toList();
        var resources = stock.resources(); ResourceStockSource next;
        switch (change) {
            case ResourceStockSourceChange.ColdHeld held -> { held.claim().requireCapacity(resources); next = expected.hold(held.claim()); }
            case ResourceStockSourceChange.ColdReleased released -> next = expected.release(released.lease());
            case ResourceStockSourceChange.BeginLoad load -> {
                if (load.operation().sequence() != stock.revision() + 1) throw new IllegalArgumentException("source load has a stale owner admission");
                next = expected.begin(load.operation(), current, load.hotExactImage());
            }
            case ResourceStockSourceChange.Loaded loaded -> {
                var declared = loaded.layouts().stream().map(value -> value.expected().id()).collect(java.util.stream.Collectors.toSet());
                if (!declared.equals(accounts)) throw new IllegalArgumentException("source load omits or invents an account");
                for (var layout : loaded.layouts()) resources = layout.apply(resources);
                next = expected.loaded(expected.loading().orElseThrow());
            }
            case ResourceStockSourceChange.Detached detached -> {
                if (detached.operation().sequence() != stock.revision() + 1 || !new HashSet<>(current).equals(new HashSet<>(detached.witnessed())))
                    throw new IllegalArgumentException("source detachment lost its current witnessed bindings");
                for (var account : accounts) {
                    var bindings = resources.bindingsAtAccount(account);
                    if (bindings.isEmpty()) throw new IllegalArgumentException("source detachment lacks a complete physical account");
                    resources = resources.releaseBindings(account, bindings.getFirst().authorityEpoch());
                }
                next = expected.detached(current, detached.exactWitness());
            }
            case ResourceStockSourceChange.Stored stored -> {
                // Reuse the complete account/layout checks, then release their
                // physical bindings atomically; no intermediate HOT is published.
                var loaded = apply(stock, new ResourceStockSourceChange.Loaded(expected,
                        new OwnerOperationId(stored.operation().producer(), OwnerOperationId.Kind.RESOURCE_SOURCE_LOADED, expected.generation()), stored.layouts()));
                resources = loaded.resources();
                var witnessed = accounts.stream().flatMap(account -> loaded.resources().bindingsAtAccount(account).stream())
                        .sorted(Comparator.comparing(PhysicalStackBinding::id)).toList();
                for (var account : accounts) {
                    var bindings = resources.bindingsAtAccount(account);
                    resources = resources.releaseBindings(account, bindings.getFirst().authorityEpoch());
                }
                next = loaded.sources().containers().get(id).detached(witnessed, stored.exactWitness());
            }
            case ResourceStockSourceChange.LoadCancelled ignored -> {
                // A load from HOT retained bindings until either exposure or
                // this saved-image confirmation. Cold predecessors have none.
                for (var account : accounts) {
                    var bindings = resources.bindingsAtAccount(account);
                    if (!bindings.isEmpty()) resources = resources.releaseBindings(account, bindings.getFirst().authorityEpoch());
                }
                next = expected.cancelled();
            }
            case ResourceStockSourceChange.Conflict ignored -> next = new ResourceStockSource(expected.owner(), id, expected.generation(),
                    ResourceStockSource.Phase.CONFLICT, expected.savedImage(), expected.savedExactImage(), Optional.empty(), expected.leaseSequence(), Optional.empty());
        }
        return new Transition(new ResourceStockSources(ImmutableLookupMap.withEntry(containers, id, next),
                ImmutableLookupMap.withEntry(receipts, id, change)), resources);
    }
}
