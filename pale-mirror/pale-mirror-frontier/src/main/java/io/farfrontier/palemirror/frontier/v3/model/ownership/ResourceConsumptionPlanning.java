package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Pure reads of accepted consumer claims. Actual splitting remains stock-owned. */
public final class ResourceConsumptionPlanning {
    private ResourceConsumptionPlanning() { }
    public static Optional<ResourceConsumptionCommitment> accepted(ResourceStockState stock, SubjectId activity) {
        return stock.allocations().plan().stream().flatMap(value -> value.consumptions().stream())
                .filter(value -> value.id().equals(activity)).findFirst();
    }
    private static List<ClaimAllocation> claims(FungibleResourceLedger resources, ResourceConsumptionCommitment.Use use, SubjectId account, String item) {
        var held = resources.accounts().get(account);
        if (held == null) return List.of();
        return held.claimQuantities().keySet().stream().map(resources.claims()::get)
                .filter(value -> value.claimantId().equals(use.id()) && value.itemKind().equals(item)
                    && ResourceConsumptionClaims.reservation(value, account))
                .sorted(Comparator.comparing(ClaimAllocation::id)).toList();
    }
    public static int quantity(FungibleResourceLedger resources, ResourceConsumptionCommitment.Use use, SubjectId account, String item,
            Map<SubjectId, Integer> unavailable) {
        int total = 0;
        for (var claim : claims(resources, use, account, item))
            for (var lot : claim.lotQuantities().entrySet()) total += Math.max(0, lot.getValue() - unavailable.getOrDefault(lot.getKey(), 0));
        return total;
    }
    /** Read-only quote validation across the assignment handoff: its own
     * reserved units replace free units, never add a second copy. Execution
     * continues to require the exact assigned claim through select/slice. */
    public static int adviceQuantity(FungibleResourceLedger resources, Optional<ResourceConsumptionCommitment.Use> use,
            SubjectId account, SubjectId owner, String item) {
        int free = resources.unclaimedQuantity(account, owner, item);
        return Math.addExact(free, use.map(value -> quantity(resources, value, account, item, Map.of())).orElse(0));
    }
    public static Optional<FungibleResourceCustodySupport.LotSelection> select(FungibleResourceLedger resources, ResourceConsumptionCommitment.Use use,
            SubjectId account, String item, int quantity, Map<SubjectId, Integer> unavailable) {
        for (var claim : claims(resources, use, account, item)) {
            int remaining = Math.min(64, quantity); var lots = new TreeMap<SubjectId, Integer>();
            for (var entry : new TreeMap<>(claim.lotQuantities()).entrySet()) {
                int count = Math.min(remaining, Math.max(0, entry.getValue() - unavailable.getOrDefault(entry.getKey(), 0)));
                if (count > 0) { lots.put(entry.getKey(), count); remaining -= count; }
                if (remaining == 0) break;
            }
            if (!lots.isEmpty()) return Optional.of(new FungibleResourceCustodySupport.LotSelection(account, lots));
        }
        return Optional.empty();
    }
    public static Optional<ResourceConsumptionCommitment.Slice> slice(FungibleResourceLedger resources, ResourceConsumptionCommitment.Use use,
            ActorContainerItemOrder order) {
        if (!order.ownerId().equals(use.id()) || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                || order.direction() != ActorContainerItemOrder.Direction.TAKE) return Optional.empty();
        return claims(resources, use, portion.sourceAccountId(), portion.itemKind()).stream()
                .filter(claim -> portion.lotQuantities().entrySet().stream().allMatch(entry -> entry.getValue() <= claim.lotQuantities().getOrDefault(entry.getKey(), 0)))
                .findFirst().map(claim -> {
                    var identity = use.id().value() + "\0" + order.actorId().value() + "\0" + order.goalOrdinal() + "\0" + order.goalRevision();
                    var id = new SubjectId("claim:consumer-load-" + UUID.nameUUIDFromBytes(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                    return new ResourceConsumptionCommitment.Slice(use, portion.sourceAccountId(), claim.id(), id, portion.lotQuantities());
                });
    }
    /** Disposable load projection: split only the selected reservation so the
     * next fragment cannot allocate those units again. No published state changes. */
    public static FungibleResourceLedger allocate(FungibleResourceLedger resources, ResourceConsumptionCommitment.Slice slice, ClaimAllocation promise) {
        var parent = resources.claims().get(slice.reservation());
        var remaining = new HashMap<>(parent.lotQuantities());
        slice.lots().forEach((lot, count) -> remaining.compute(lot, (id, held) -> held.equals(count) ? null : held - count));
        var bindings = resources.bindingsAtAccount(slice.account());
        long epoch = bindings.isEmpty() ? -1 : bindings.getFirst().authorityEpoch();
        resources = epoch < 0 ? resources.releaseClaim(slice.account(), parent.id()) : resources.releaseBoundClaim(slice.account(), parent.id(), epoch);
        if (!remaining.isEmpty()) {
            var rest = new ClaimAllocation(parent.id(), parent.claimantId(), parent.economicOwnerId(), parent.itemKind(), parent.quantity() - slice.quantity(), remaining, parent.purpose());
            resources = epoch < 0 ? resources.reserve(rest, slice.account()) : resources.reserveBound(rest, slice.account(), epoch);
        }
        return epoch < 0 ? resources.reserve(promise, slice.account()) : resources.reserveBound(promise, slice.account(), epoch);
    }
    public static ActorContainerItemOrder executing(ActorContainerItemOrder order, ResourceConsumptionCommitment.Slice slice) {
        var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        if (!portion.sourceAccountId().equals(slice.account()) || !portion.lotQuantities().equals(slice.lots()))
            throw new IllegalArgumentException("consumer execution changed its selected food");
        return new ActorContainerItemOrder(order.ownerId(), order.actorId(), order.direction(),
                new ActorContainerItemOrder.Portion.Fungible(portion.sourceAccountId(), portion.sourceCustody(), portion.destinationAccountId(), portion.destinationCustody(),
                        Optional.of(slice.executionClaim()), portion.itemKind(), portion.lotQuantities()), order.containerEndpoint(), order.station(), order.actorSlot(), order.goalOrdinal(), order.goalRevision());
    }
}
