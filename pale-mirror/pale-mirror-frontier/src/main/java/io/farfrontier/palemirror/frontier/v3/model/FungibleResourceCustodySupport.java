package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Narrow canonical queries shared by recipe and hive owners; it never infers stock from Vanilla. */
public final class FungibleResourceCustodySupport {
    private FungibleResourceCustodySupport() { }
    /** Discovery by explicitly declared custody; ownership/claims remain ledger checks. */
    public static java.util.List<CustodyAccount> accountsAt(FungibleResourceLedger ledger, ResourceCustody holder) {
        return FungibleResourceReadIndex.accountsAt(Objects.requireNonNull(ledger), holder);
    }
    /** Exact changed account holders, including both ends of a move and the
     * previous holder of a removed account. Claim/presentation row changes also
     * count; this delta supplies no resource, process or interaction authority. */
    public static java.util.Set<ResourceCustody.Container> changedContainerHolders(
            FungibleResourceLedger before, FungibleResourceLedger after) {
        Objects.requireNonNull(before); Objects.requireNonNull(after);
        if (before.accounts() == after.accounts()) return java.util.Set.of();
        var holders = new java.util.HashSet<ResourceCustody.Container>();
        ImmutableMapChanges.forEachIdentityChangedKey(before.accounts(), after.accounts(), id -> {
            var old = before.accounts().get(id); var next = after.accounts().get(id);
            if (old != null && old.custody() instanceof ResourceCustody.Container holder) holders.add(holder);
            if (next != null && next.custody() instanceof ResourceCustody.Container holder) holders.add(holder);
        });
        return java.util.Set.copyOf(holders);
    }
    /** Shared allocation authority query; neither recipe nor commercial policy belongs here. */
    public static boolean canReserve(FrontierWorldState state, LotSelection input) {
        var resources = state.inventory().fungibleResources();
        var account = resources.accounts().get(input.accountId());
        if (account == null || !(account.custody() instanceof ResourceCustody.Container container)
                || ReferenceContainerCustody.blocksCanonicalUse(state, container.containerId())) return false;
        if(!canUseUnclaimed(state,input))return false;
        var bindings = FungibleBindingReadIndex.forAccount(resources, input.accountId());
        if (!ReferenceContainerCustody.hasLiveCustody(state, container.containerId())) return bindings.isEmpty();
        if (!ReferenceContainerCustody.hasOperationalCustody(state, container.containerId())) return false;
        return hasCurrentPhysicalPortion(state, input.accountId(), input.lotQuantities());
    }

    /** Source-neutral quantity/title/claim check. Endpoint custody and binding permission are separate. */
    public static boolean canUseUnclaimed(FrontierWorldState state,LotSelection input){
        return canUseUnclaimed(state.inventory().fungibleResources(),input);
    }
    public static boolean canUseUnclaimed(FungibleResourceLedger resources,LotSelection input){
        return canUseUnclaimed(resources, input, Map.of());
    }
    /** Consumer-owned pending allocations are a planning restriction, never a second stock ledger. */
    public static boolean canUseUnclaimed(FungibleResourceLedger resources, LotSelection input, Map<SubjectId, Integer> unavailable) {
        var account=resources.accounts().get(input.accountId());if(account==null)return false;
        ResourceLot first = resources.lots().get(input.firstLotId());
        if (first == null || resources.unclaimedQuantity(input.accountId(), first.economicOwnerId(), first.itemKind()) < input.quantity()) return false;
        for (var entry : input.lotQuantities().entrySet()) {
            ResourceLot lot = resources.lots().get(entry.getKey());
            if (lot == null || !lot.economicOwnerId().equals(first.economicOwnerId()) || !lot.itemKind().equals(first.itemKind())) return false;
            int pinned = account.claimQuantities().keySet().stream().map(resources.claims()::get)
                    .mapToInt(claim -> claim.lotQuantities().getOrDefault(entry.getKey(), 0)).sum();
            if (entry.getValue() > account.lotQuantities().getOrDefault(entry.getKey(), 0) - (long) pinned - unavailable.getOrDefault(entry.getKey(), 0)) return false;
        }
        return true;
    }

    /** Acquiring container custody precedes material binding. Claimed and unclaimed
     * consumers must await the exact portion's binding, not substitute a COLD effect. */
    public static boolean hasCurrentPhysicalPortion(FrontierWorldState state, SubjectId accountId,
                                                   Map<SubjectId, Integer> portion) {
        var resources = state.inventory().fungibleResources();
        var account = resources.accounts().get(accountId);
        if (account == null || !(account.custody() instanceof ResourceCustody.Container container)
                || portion.isEmpty() || !ReferenceContainerCustody.hasOperationalCustody(state, container.containerId())
                || ReferenceContainerCustody.blocksCanonicalUse(state, container.containerId())) return false;
        var bindings = FungibleBindingReadIndex.forAccount(resources, accountId);
        long epoch = state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(container.containerId())).authorityEpoch();
        return !bindings.isEmpty() && bindings.stream().allMatch(binding -> binding.authorityEpoch() == epoch)
                && portion.entrySet().stream().allMatch(entry -> entry.getValue() > 0
                    && account.lotQuantities().getOrDefault(entry.getKey(), 0) >= entry.getValue()
                    && bindings.stream().mapToInt(binding -> binding.lotQuantities().getOrDefault(entry.getKey(), 0)).sum() >= entry.getValue());
    }

    public static Optional<LotAtContainer> firstAtContainer(FrontierWorldState state, SubjectId containerId, String itemKind, int minimumQuantity) {
        Objects.requireNonNull(state, "resource state"); Objects.requireNonNull(containerId, "resource container");
        if (itemKind == null || itemKind.isBlank() || minimumQuantity < 1) throw new IllegalArgumentException("resource query is invalid");
        FungibleResourceLedger resources = state.inventory().fungibleResources();
        return resources.accounts().values().stream().filter(account -> account.custody() instanceof ResourceCustody.Container container
                        && container.containerId().equals(containerId)).flatMap(account -> account.lotQuantities().entrySet().stream()
                        .filter(entry -> entry.getValue() >= minimumQuantity).map(entry -> new LotAtContainer(account.id(), resources.lots().get(entry.getKey()), entry.getValue())))
                .filter(value -> value.lot().itemKind().equals(itemKind)).sorted(Comparator.comparing(value -> value.lot().id())).findFirst();
    }

    /** All independently owned accounts in one finite physical compartment. */
    public static List<CustodyAccount> accountsAtContainer(FungibleResourceLedger resources, SubjectId containerId) {
        return FungibleResourceReadIndex.containerAccounts(resources, containerId);
    }

    public static Optional<CustodyAccount> accountAtContainer(FrontierWorldState state, SubjectId containerId) {
        Objects.requireNonNull(state, "resource state"); Objects.requireNonNull(containerId, "resource container");
        return FungibleResourceReadIndex.container(state.inventory().fungibleResources(), containerId);
    }

    public static Optional<CustodyAccount> accountAtContainer(FrontierWorldState state, SubjectId containerId,
            ContainerSectionId section) {
        return FungibleResourceReadIndex.container(state.inventory().fungibleResources(), containerId, section);
    }

    /**
     * Deterministic recipe candidate, not a reservation. The caller must commit a claim and
     * retain this exact lot map before any physical write; account-level unclaimed stock alone
     * cannot protect the chosen lot identities from a competing consumer.
     */
    public static Optional<LotSelection> selectAtContainer(FrontierWorldState state, SubjectId containerId,
                                                           SubjectId economicOwnerId, String itemKind, int quantity) {
        Objects.requireNonNull(state, "resource state"); Objects.requireNonNull(containerId, "resource container");
        Objects.requireNonNull(economicOwnerId, "resource owner");
        if (itemKind == null || itemKind.isBlank() || quantity < 1 || quantity > 64) {
            throw new IllegalArgumentException("recipe lot selection is invalid");
        }
        var account = accountAtContainer(state, containerId).orElse(null);
        if (account == null) return Optional.empty();
        return selectAtAccount(state.inventory().fungibleResources(), account.id(), economicOwnerId, itemKind, quantity);
    }

    /** Source-neutral allocation query; eligibility and physical access belong to the caller's port. */
    public static Optional<LotSelection> selectAtAccount(FungibleResourceLedger resources, SubjectId accountId,
                                                        SubjectId economicOwnerId, String itemKind, int quantity) {
        return selectAtAccount(resources, accountId, economicOwnerId, itemKind, quantity, Map.of());
    }
    public static Optional<LotSelection> selectAtAccount(FungibleResourceLedger resources, SubjectId accountId,
            SubjectId economicOwnerId, String itemKind, int quantity, Map<SubjectId, Integer> unavailable) {
        Objects.requireNonNull(resources); Objects.requireNonNull(accountId); Objects.requireNonNull(economicOwnerId);
        if (itemKind == null || itemKind.isBlank() || quantity < 1 || quantity > 64)
            throw new IllegalArgumentException("resource lot selection is invalid");
        var account = resources.accounts().get(accountId);
        if (account == null) return Optional.empty();
        if (resources.unclaimedQuantity(account.id(), economicOwnerId, itemKind) < quantity) return Optional.empty();
        Map<SubjectId, Integer> pinned = new java.util.HashMap<>(unavailable);
        account.claimQuantities().keySet().forEach(claimId -> {
            ClaimAllocation claim = resources.claims().get(claimId);
            claim.lotQuantities().forEach((lotId, count) -> pinned.merge(lotId, count, Integer::sum));
        });
        Map<SubjectId, Integer> selected = new LinkedHashMap<>();
        int remaining = quantity;
        for (var entry : account.lotQuantities().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            ResourceLot lot = resources.lots().get(entry.getKey());
            if (!lot.economicOwnerId().equals(economicOwnerId) || !lot.itemKind().equals(itemKind)) continue;
            int take = Math.min(remaining, Math.max(0, entry.getValue() - pinned.getOrDefault(lot.id(), 0)));
            if (take > 0) selected.put(lot.id(), take);
            remaining -= take;
            if (remaining == 0) break;
        }
        return remaining == 0 ? Optional.of(new LotSelection(account.id(), selected)) : Optional.empty();
    }

    public static int unclaimedQuantity(FungibleResourceLedger resources, SubjectId accountId,
            SubjectId economicOwner, String kind, Map<SubjectId, Integer> unavailable) {
        var account = resources.accounts().get(accountId); if (account == null) return 0;
        int available = resources.unclaimedQuantity(accountId, economicOwner, kind);
        for (var entry : unavailable.entrySet()) {
            var lot = resources.lots().get(entry.getKey());
            if (lot == null || !lot.economicOwnerId().equals(economicOwner) || !lot.itemKind().equals(kind)) continue;
            int claimed = account.claimQuantities().keySet().stream().map(resources.claims()::get)
                    .mapToInt(claim -> claim.lotQuantities().getOrDefault(entry.getKey(), 0)).sum();
            available -= Math.min(entry.getValue(), Math.max(0, account.lotQuantities().getOrDefault(entry.getKey(), 0) - claimed));
        }
        return Math.max(0, available);
    }

    public record LotSelection(SubjectId accountId, Map<SubjectId, Integer> lotQuantities) {
        public LotSelection {
            Objects.requireNonNull(accountId, "resource account");
            lotQuantities = Map.copyOf(Objects.requireNonNull(lotQuantities, "selected resource lots"));
            if (lotQuantities.isEmpty() || lotQuantities.size() > 64 || lotQuantities.values().stream().anyMatch(value -> value == null || value < 1 || value > 64)
                    || lotQuantities.values().stream().mapToInt(Integer::intValue).sum() > 64) {
                throw new IllegalArgumentException("recipe lot selection exceeds its bounded input");
            }
        }

        public int quantity() { return lotQuantities.values().stream().mapToInt(Integer::intValue).sum(); }
        public SubjectId firstLotId() { return lotQuantities.keySet().stream().min(Comparator.naturalOrder()).orElseThrow(); }
    }

    public record LotAtContainer(SubjectId accountId, ResourceLot lot, int quantity) {
        public LotAtContainer {
            Objects.requireNonNull(accountId, "resource account"); Objects.requireNonNull(lot, "resource lot");
            if (quantity < 1 || quantity > lot.quantity()) throw new IllegalArgumentException("resource custody quantity is invalid");
        }
    }
}
