package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.stream.Stream;

/** Complete reads of hive growth admission, not a second stock ledger. New
 * stock/accounts at a previously empty declared store invalidate negative advice.
 * Foreign settlement stock is not part of this owner's calculation basis. */
record HiveGrowthStartInputs(FrontierBootstrap bootstrap, HiveColony colony,
        StrategicTask task, StrategicObjective objective, List<Store> stores) {
    private static final ImmutableGroupView<SubjectId, ExactItemStack, SubjectId> ITEMS = new ImmutableGroupView<>();
    private static final ImmutableGroupView<SubjectId, CustodyAccount, SubjectId> ACCOUNTS = new ImmutableGroupView<>();

    record Account(CustodyAccount custody, Map<SubjectId, ResourceLot> lots,
            Map<SubjectId, ClaimAllocation> claims, List<PhysicalStackBinding> bindings) { }
    record Store(HiveOrgan organ, boolean operational, ContainerRecord container, ContainerSurface surface,
            PhysicalCustodyLease lease, PhysicalReplicaRecord replica,
            boolean blocked, boolean live, List<Integer> availableSlots,
            List<ExactItemStack> exactItems, List<Account> accounts) { }

    static HiveGrowthStartInputs capture(FrontierWorldState state, SubjectId taskId) {
        var task = state.strategicPlans().tasks().get(taskId);
        var stores = Stream.concat(state.bootstrap().hive().organs().stream(), state.hiveColony().addedOrgans().values().stream())
                .filter(organ -> organ.kind() == HiveOrganKind.STORE)
                .sorted(Comparator.comparing(HiveOrgan::id)).map(organ -> store(state, organ)).toList();
        return new HiveGrowthStartInputs(state.bootstrap(), state.hiveColony(), task,
                task == null ? null : state.strategicPlans().objectives().get(task.objectiveId()), stores);
    }

    private static Store store(FrontierWorldState state, HiveOrgan organ) {
        var id = organ.containerId().orElseThrow();
        var inventory = state.inventory(); var resources = inventory.fungibleResources();
        var items = ITEMS.unorderedRows(HiveGrowthStartInputs.class, inventory.items(),
                item -> item.custody() instanceof InventoryCustody.ContainerSlot slot ? Set.of(slot.containerId()) : Set.of(), id)
                .stream().sorted(Comparator.comparing(ExactItemStack::id)).toList();
        var accounts = ACCOUNTS.unorderedRows(HiveGrowthStartInputs.class, resources.accounts(),
                account -> account.custody() instanceof ResourceCustody.Container holder ? Set.of(holder.containerId()) : Set.of(), id)
                .stream().sorted(Comparator.comparing(CustodyAccount::id)).map(account -> {
                    var lots = new LinkedHashMap<SubjectId, ResourceLot>();
                    account.lotQuantities().keySet().forEach(key -> lots.put(key, resources.lots().get(key)));
                    var claims = new LinkedHashMap<SubjectId, ClaimAllocation>();
                    account.claimQuantities().keySet().forEach(key -> claims.put(key, resources.claims().get(key)));
                    return new Account(account, Map.copyOf(lots), Map.copyOf(claims), FungibleBindingReadIndex.forAccount(resources, account.id()));
                }).toList();
        return new Store(organ, state.isHiveOrganOperational(organ.id()), inventory.containers().get(id),
                inventory.surfaces().get(id), state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(id)),
                state.replicaCustody().replicas().get(id), ReferenceContainerCustody.blocksCanonicalUse(state, id),
                ReferenceContainerCustody.hasLiveCustody(state, id), inventory.availableSlots(id), items, accounts);
    }
}
