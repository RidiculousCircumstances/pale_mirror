package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Station-owned active-operation read image, including absent compartment
 * accounts and output identities. No foreign inventory or actor snapshot. */
public record ProductionStationInputs(FrontierBootstrap bootstrap, ContainerRecord record,
        ContainerSurface surface, ProductionStations.Machine machine, PhysicalCustodyLease lease,
        PhysicalReplicaRecord replica, boolean blocked, boolean live, boolean operational, boolean pending,
        List<ExactItemStack> exactItems, Map<ContainerSectionId, Optional<Account>> accounts,
        ExactItemStack existingExactOutput, ResourceLot existingFungibleOutput) {
    public record Account(CustodyAccount custody, Map<SubjectId, ResourceLot> lots,
            Map<SubjectId, ClaimAllocation> claims, List<PhysicalStackBinding> bindings) { }

    public static ProductionStationInputs capture(FrontierWorldState state, SubjectId stationId) {
        var inventory = state.inventory(); var resources = inventory.fungibleResources();
        var record = ProductionStationEnergy.record(state, stationId); var spec = record.productionStation().orElseThrow();
        var accounts = new TreeMap<ContainerSectionId, Optional<Account>>();
        for (var section : spec.compartmentLayout().sections().keySet()) {
            accounts.put(section, FungibleResourceCustodySupport.accountAtContainer(state, record.id(), section).map(account -> {
                var lots = new TreeMap<SubjectId, ResourceLot>(); var claims = new TreeMap<SubjectId, ClaimAllocation>();
                account.lotQuantities().keySet().forEach(id -> lots.put(id, Objects.requireNonNull(resources.lots().get(id))));
                account.claimQuantities().keySet().forEach(id -> claims.put(id, Objects.requireNonNull(resources.claims().get(id))));
                return new Account(account, Map.copyOf(lots), Map.copyOf(claims), FungibleBindingReadIndex.forAccount(resources, account.id()));
            }));
        }
        var machine = state.productionStations().require(stationId);
        var output = machine.operation().map(ProductionOperation::outputId).orElse(null);
        return new ProductionStationInputs(state.bootstrap(), record, inventory.surfaces().get(record.id()), machine,
                state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(record.id())),
                state.replicaCustody().replicas().get(record.id()), ReferenceContainerCustody.blocksCanonicalUse(state, record.id()),
                ReferenceContainerCustody.hasLiveCustody(state, record.id()), ReferenceContainerCustody.hasOperationalCustody(state, record.id()),
                ContainerPhysicalAuthorityComposition.pending(state, record.id()),
                List.copyOf(ExactItemReadIndex.containers(inventory).getOrDefault(record.id(), List.of())), Map.copyOf(accounts),
                output == null ? null : inventory.items().get(output), output == null ? null : resources.lots().get(output));
    }

    public boolean matches(FrontierWorldState current) {
        if (current.bootstrap() != bootstrap || !record.equals(current.inventory().containers().get(record.id()))
                || !machine.equals(current.productionStations().machines().get(machine.stationId()))) return false;
        return equals(capture(current, machine.stationId()));
    }
}
