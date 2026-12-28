package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Stock-owned reservations for accepted consumers. Uses the common quantity,
 * claim and HOT binding ledger; it neither schedules work nor creates inventory. */
final class ResourceConsumptionClaims {
    private ResourceConsumptionClaims() { }
    record Changed(FungibleResourceLedger resources, ResourceAllocationState allocations) { }

    static SubjectId reservation(SubjectId commitment, SubjectId account, int chunk) {
        if (chunk < 0 || chunk >= 64) throw new IllegalArgumentException("consumer reservation chunk is outside its bound");
        return new SubjectId(prefix(commitment, account) + chunk);
    }
    private static String prefix(SubjectId commitment, SubjectId account) {
        var identity = UUID.nameUUIDFromBytes((commitment.value() + "\0" + account.value()).getBytes(StandardCharsets.UTF_8));
        return "claim:consumption-" + identity + "-";
    }
    static boolean reservation(ClaimAllocation claim, SubjectId account) {
        if (claim.purpose() != ClaimPurpose.EXTERNAL_RESERVATION) return false;
        var prefix = prefix(claim.claimantId(), account);
        if (!claim.id().value().startsWith(prefix)) return false;
        try { return reservation(claim.claimantId(), account, Integer.parseInt(claim.id().value().substring(prefix.length()))).equals(claim.id()); }
        catch (IllegalArgumentException invalid) { return false; }
    }
    private static FungibleResourceLedger reserve(FungibleResourceLedger resources, SubjectId account, ClaimAllocation claim) {
        var bindings = resources.bindingsAtAccount(account);
        return bindings.isEmpty() ? resources.reserve(claim, account)
                : resources.reserveBound(claim, account, bindings.getFirst().authorityEpoch());
    }
    private static FungibleResourceLedger release(FungibleResourceLedger resources, SubjectId account, SubjectId claim) {
        var bindings = resources.bindingsAtAccount(account);
        return bindings.isEmpty() ? resources.releaseClaim(account, claim)
                : resources.releaseBoundClaim(account, claim, bindings.getFirst().authorityEpoch());
    }
    private static ResourceAllocationState receipts(ResourceAllocationState state,
            Map<CanonicalOwnerId, ResourceConsumptionReceipt> receipts) {
        if (state.consumptions().equals(receipts)) return state;
        return new ResourceAllocationState(state.plan(), state.remaining(), state.unassigned(), state.shortfalls(), receipts, state.householdConsumed(), state.materialProgress(), state.productionUse());
    }

    /** Resolve actual units after a plan or stock consequence. References point
     * at ledger claims; they are not a copied quantity balance. */
    static Changed reconcile(CanonicalOwnerId stock, FungibleResourceLedger resources,
            ResourceAllocationState allocations, SettlementProductionPlan decision, ResourceStockSources sources,
            java.util.function.Predicate<SubjectId> busy, boolean assigningDecision) {
        if (!decision.owner().world().equals(stock.world()) || !decision.owner().subject().equals(stock.subject()))
            throw new IllegalArgumentException("consumer decision belongs to another stock owner");
        if (decision.consumptions().isEmpty() && allocations.consumptions().values().stream().allMatch(value -> value.reservations().isEmpty()))
            return new Changed(resources, allocations);
        var selected = new HashMap<CanonicalOwnerId, ResourceConsumptionCommitment>();
        decision.consumptions().forEach(value -> selected.put(value.consumer(), value));
        var next = new HashMap<>(allocations.consumptions());
        var household = allocations.protectedHousehold(decision, resources);
        // Cancellation never confiscates a fragment already given to a real
        // execution. Its normal unused/applied/release protocol finishes it.
        for (var entry : allocations.consumptions().entrySet()) {
            var previous = entry.getValue(); var current = selected.get(entry.getKey());
            var refs = new HashMap<>(previous.reservations());
            for (var ref : previous.reservations().entrySet()) {
                var claim = resources.claims().get(ref.getKey());
                if (claim == null) { refs.remove(ref.getKey()); continue; }
                if (current != null && current.id().equals(previous.use().id())
                        && current.sources().contains(resources.accounts().get(ref.getValue()).custody())
                        && household.getOrDefault(current.item(), 0L) == 0) continue;
                if (busy.test(ref.getValue())) continue;
                resources = release(resources, ref.getValue(), ref.getKey()); refs.remove(ref.getKey());
            }
            next.put(entry.getKey(), new ResourceConsumptionReceipt(previous.use(), previous.loadedAccounts(), refs, previous.pending()));
        }
        var warehouseBudget = new HashMap<String, Long>();
        var householdBudget = new TreeMap<String, Long>();
        var householdResources = resources;
        household.forEach((item, needed) -> {
            long available = householdResources.accounts().values().stream().filter(account -> account.custody() instanceof ResourceCustody.Container container
                    && Optional.ofNullable(sources.containers().get(container.containerId())).filter(ResourceStockSource::available).isPresent())
                    .mapToLong(account -> householdResources.unclaimedQuantity(account.id(), stock.subject(), item)).sum();
            householdBudget.put(item, Math.max(0, available - needed));
        });
        var managed = decision.consumptions().stream().map(ResourceConsumptionCommitment::item).filter(allocations::manages).distinct().toList();
        boolean needsAssignment = decision.consumptions().stream().anyMatch(value -> {
            var receipt = next.get(value.consumer());
            return receipt == null || !receipt.use().id().equals(value.id()) || receipt.covered() < value.quantity();
        });
        if (!assigningDecision && needsAssignment && !managed.isEmpty()) {
            for (var account : resources.accounts().values()) if (account.custody() instanceof ResourceCustody.Container container
                    && container.section().equals(ContainerSectionId.STOCK) && decision.stores().contains(container.containerId()))
                for (var item : managed)
                    warehouseBudget.merge(item, (long) resources.unclaimedQuantity(account.id(), stock.subject(), item), Math::addExact);
            allocations.remaining().forEach((use, count) -> warehouseBudget.computeIfPresent(use.item(), (item, free) -> free - count));
            warehouseBudget.replaceAll((item, free) -> Math.max(0, free));
        }
        for (var commitment : decision.consumptions()) {
            var previous = next.get(commitment.consumer());
            if (previous == null || !previous.use().id().equals(commitment.id())) {
                if (previous != null && (previous.pending().isPresent() || !previous.reservations().isEmpty())) continue;
                previous = new ResourceConsumptionReceipt(commitment.use(), Map.of(), Map.of(), Optional.empty());
            } else if (!previous.use().equals(commitment.use())) {
                if (previous.loaded() != 0 || previous.pending().isPresent())
                    throw new IllegalArgumentException("consumer decision changed an admitted execution");
                previous = new ResourceConsumptionReceipt(commitment.use(), Map.of(), previous.reservations(), Optional.empty());
            }
            var refs = new HashMap<>(previous.reservations());
            int needed = Math.max(0, commitment.quantity() - previous.covered());
            int retained = 0;
            for (var ref : previous.reservations().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                var claim = resources.claims().get(ref.getKey());
                if (claim == null) { refs.remove(ref.getKey()); continue; }
                if (retained + claim.quantity() > needed && !busy.test(ref.getValue())) {
                    resources = release(resources, ref.getValue(), ref.getKey()); refs.remove(ref.getKey());
                    if (!assigningDecision && resources.accounts().get(ref.getValue()).custody() instanceof ResourceCustody.Container container
                            && container.section().equals(ContainerSectionId.STOCK))
                        warehouseBudget.merge(commitment.item(), (long) claim.quantity(), Math::addExact);
                } else retained += claim.quantity();
            }
            needed = Math.max(0, needed - retained);
            if (needed > 0) for (var original : resources.accounts().values().stream().sorted(Comparator.comparing(CustodyAccount::id)).toList()) {
                if (needed == 0) break;
                if (!(original.custody() instanceof ResourceCustody.Container container) || !commitment.sources().contains(container)
                        || Optional.ofNullable(sources.containers().get(container.containerId())).filter(ResourceStockSource::available).isEmpty()
                        || busy.test(original.id())) continue;
                int available = resources.unclaimedQuantity(original.id(), stock.subject(), commitment.item());
                if (householdBudget.containsKey(commitment.item())) available = (int) Math.min(available, householdBudget.get(commitment.item()));
                if (!assigningDecision && allocations.manages(commitment.item()) && container.section().equals(ContainerSectionId.STOCK))
                    available = (int) Math.min(available, warehouseBudget.getOrDefault(commitment.item(), 0L));
                while (available > 0 && needed > 0) {
                    ClaimAllocation extending = null; SubjectId id = null;
                    for (int chunk = 0; chunk < 64; chunk++) {
                        var candidate = reservation(commitment.id(), original.id(), chunk);
                        var held = resources.claims().get(candidate);
                        if (held == null || refs.containsKey(candidate) && held.quantity() < 64) {
                            id = candidate; extending = held; break;
                        }
                    }
                    if (id == null) break;
                    int count = Math.min(Math.min(available, needed), 64 - (extending == null ? 0 : extending.quantity()));
                    var portion = FungibleResourceCustodySupport.selectAtAccount(resources, original.id(), stock.subject(), commitment.item(), count).orElseThrow();
                    var lots = new HashMap<>(portion.lotQuantities());
                    if (extending != null) {
                        extending.lotQuantities().forEach((lot, quantity) -> lots.merge(lot, quantity, Math::addExact));
                        resources = release(resources, original.id(), extending.id());
                    }
                    resources = reserve(resources, original.id(), new ClaimAllocation(id, commitment.id(), stock.subject(), commitment.item(),
                            count + (extending == null ? 0 : extending.quantity()), lots, ClaimPurpose.EXTERNAL_RESERVATION));
                    refs.put(id, original.id()); available -= count; needed -= count;
                    if (householdBudget.containsKey(commitment.item())) householdBudget.compute(commitment.item(), (item, free) -> free - count);
                    if (!assigningDecision && allocations.manages(commitment.item()) && container.section().equals(ContainerSectionId.STOCK))
                        warehouseBudget.compute(commitment.item(), (item, free) -> free - count);
                }
            }
            next.put(commitment.consumer(), new ResourceConsumptionReceipt(previous.use(), previous.loadedAccounts(), refs, previous.pending()));
        }
        return new Changed(resources, receipts(allocations, next));
    }

    static Changed borrow(CanonicalOwnerId stock, FungibleResourceLedger resources,
            ResourceAllocationState allocations, ResourceStockChange.Borrow access,
            ResourceConsumptionCommitment.Slice slice) {
        var commitment = allocations.plan().stream().flatMap(plan -> plan.consumptions().stream())
                .filter(value -> value.use().equals(slice.use())).findFirst().orElseThrow(
                        () -> new IllegalArgumentException("consumer portion has no accepted economic commitment"));
        if (!access.client().equals(commitment.consumer()) || !access.activity().controller().equals(commitment.consumer())
                || !access.activity().execution().activityOwnerId().equals(commitment.id()))
            throw new IllegalArgumentException("consumer portion has another execution or controller");
        var previous = allocations.consumptions().get(commitment.consumer());
        if (previous == null || !previous.use().equals(commitment.use()))
            throw new IllegalArgumentException("consumer reservation has not been confirmed by stock");
        if (previous.pending().isPresent() || previous.loaded() + slice.quantity() > commitment.quantity())
            throw new IllegalArgumentException("consumer portion exceeds its remaining obligation");
        var account = resources.accounts().get(slice.account());
        var parent = resources.claims().get(slice.reservation());
        if (account == null || !(account.custody() instanceof ResourceCustody.Container container)
                || !commitment.sources().contains(container) || parent == null
                || !reservation(parent, account.id()) || !parent.claimantId().equals(commitment.id())
                || !parent.economicOwnerId().equals(stock.subject()) || !parent.itemKind().equals(commitment.item())
                || !slice.account().equals(previous.reservations().get(slice.reservation()))
                || account.claimQuantities().getOrDefault(parent.id(), 0) != parent.quantity()
                || resources.claims().containsKey(slice.executionClaim())
                || slice.lots().entrySet().stream().anyMatch(entry -> entry.getValue() > parent.lotQuantities().getOrDefault(entry.getKey(), 0)))
            throw new IllegalArgumentException("consumer portion changed its actual pinned reservation");
        var remaining = new HashMap<>(parent.lotQuantities());
        slice.lots().forEach((lot, count) -> remaining.compute(lot, (id, present) -> present.equals(count) ? null : present - count));
        resources = release(resources, account.id(), parent.id());
        if (!remaining.isEmpty()) resources = reserve(resources, account.id(), new ClaimAllocation(parent.id(), parent.claimantId(),
                parent.economicOwnerId(), parent.itemKind(), parent.quantity() - slice.quantity(), remaining, parent.purpose()));
        resources = reserve(resources, account.id(), new ClaimAllocation(slice.executionClaim(), commitment.id(), stock.subject(),
                commitment.item(), slice.quantity(), slice.lots(), commitment.executionPurpose()));
        var refs = new HashMap<>(previous.reservations());
        if (remaining.isEmpty()) refs.remove(parent.id());
        var next = new HashMap<>(allocations.consumptions());
        next.put(commitment.consumer(), new ResourceConsumptionReceipt(commitment.use(), previous.loadedAccounts(), refs,
                Optional.of(new ResourceConsumptionReceipt.Pending(slice, access.activity().execution(), false))));
        return new Changed(resources, receipts(allocations, next));
    }

    static Changed loaded(FungibleResourceLedger resources, ResourceAllocationState allocations,
            ResourceStockChange.Borrow access, ActorContainerItemOrder order) {
        var previous = allocations.consumptions().get(access.client());
        if (previous == null || previous.pending().isEmpty()) return new Changed(resources, allocations);
        var pending = previous.pending().orElseThrow(); var slice = pending.slice();
        if (!pending.execution().equals(access.activity().execution()) || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                || !portion.claimId().equals(Optional.of(slice.executionClaim()))) return new Changed(resources, allocations);
        if (pending.applied() || order.direction() != ActorContainerItemOrder.Direction.TAKE
                || !order.ownerId().equals(previous.use().id()) || !portion.sourceAccountId().equals(slice.account())
                || !portion.lotQuantities().equals(slice.lots()))
            throw new IllegalArgumentException("consumer outcome changed its admitted fragment");
        if (resources.claims().containsKey(slice.executionClaim()))
            resources = release(resources, portion.destinationAccountId(), slice.executionClaim());
        var next = new HashMap<>(allocations.consumptions());
        var loadedAccounts = new HashMap<>(previous.loadedAccounts());
        loadedAccounts.merge(portion.destinationAccountId(), slice.quantity(), Math::addExact);
        next.put(access.client(), new ResourceConsumptionReceipt(previous.use(), loadedAccounts, previous.reservations(),
                Optional.of(new ResourceConsumptionReceipt.Pending(slice, pending.execution(), true))));
        return new Changed(resources, receipts(allocations, next));
    }

    static Changed released(FungibleResourceLedger resources, ResourceAllocationState allocations, ResourceStockChange.Borrow access) {
        var previous = allocations.consumptions().get(access.client());
        if (previous == null || previous.pending().filter(value -> value.execution().equals(access.activity().execution())).isEmpty())
            return new Changed(resources, allocations);
        var pending = previous.pending().orElseThrow();
        if (!pending.applied() && resources.claims().containsKey(pending.slice().executionClaim()))
            resources = release(resources, pending.slice().account(), pending.slice().executionClaim());
        var next = new HashMap<>(allocations.consumptions());
        next.put(access.client(), new ResourceConsumptionReceipt(previous.use(), previous.loadedAccounts(), previous.reservations(), Optional.empty()));
        return new Changed(resources, receipts(allocations, next));
    }
}
