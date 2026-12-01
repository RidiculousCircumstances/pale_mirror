package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** An accepted consumer declares its loading stock; ordinary logistics fills it.
 * Upstream output remains unclaimed until it reaches that declared stock. */
public final class ConsumptionStagingNeeds {
    private ConsumptionStagingNeeds() { }

    public static List<CargoDeliveryNeed> read(FrontierBootstrap bootstrap, ResourceStockState stock, Collection<ContainerRecord> containers) {
        var installed = new HashMap<SubjectId, ContainerRecord>();
        containers.forEach(container -> installed.put(container.id(), container));
        var result = new ArrayList<CargoDeliveryNeed>();
        for (var commitment : stock.allocations().plan().stream().flatMap(plan -> plan.consumptions().stream()).toList()) {
            // A domain that permits direct output pickup needs no intermediate
            // store. Multiple possible stores likewise do not declare a dock.
            if (commitment.sources().size() != 1) continue;
            var destination = commitment.sources().iterator().next();
            if (!destination.section().equals(ContainerSectionId.STOCK)) continue;
            var container = installed.get(destination.containerId());
            if (container == null || !ResourceStorageSelection.permits(container, stock.owner().subject(), commitment.item(),
                    Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))) continue;
            var endpoint = container.storage().orElseThrow().endpoint();
            if (!endpoint.custody().equals(destination)) continue;
            var receipt = stock.allocations().consumptions().get(commitment.consumer());
            int covered = receipt != null && receipt.use().equals(commitment.use()) ? receipt.covered() : 0;
            for (var account : FungibleResourceCustodySupport.accountsAt(stock.resources(), destination))
                covered = Math.addExact(covered, ResourceConsumptionPlanning.quantity(stock.resources(), commitment.use(),
                        account.id(), commitment.item(), Map.of()));
            int missing = commitment.quantity() - covered;
            if (missing <= 0) continue;
            for (var source : containers) {
                if (source.productionStation().isEmpty()) continue;
                var output = source.productionStation().orElseThrow().custody(ActorContainerItemOrder.StationPort.OUTPUT);
                if (FungibleResourceCustodySupport.accountsAt(stock.resources(), output).stream().noneMatch(account ->
                        stock.resources().unclaimedQuantity(account.id(), stock.owner().subject(), commitment.item()) > 0)) continue;
                var pickup = ShipmentEndpointComposition.withdrawal(bootstrap, source, stock.owner().subject(), output, true);
                if (pickup.isEmpty()) continue;
                var identity = commitment.use() + "/" + output + "/" + destination;
                var id = new SubjectId("delivery:consumer-staging-" + UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)));
                result.add(new CargoDeliveryNeed(commitment.consumer(), id, new CargoDeliveryNeed.Relocate(pickup.orElseThrow(), endpoint),
                        new CargoDeliveryNeed.Material(commitment.item(), Math.min(64, missing)), true));
            }
        }
        return List.copyOf(result);
    }

    /** Do not send the same output to an arbitrary warehouse while a selected
     * consumer needs it at a specific loading stock. Admitted transfers still
     * finish through their retained stock continuation. */
    public static List<CargoDeliveryNeed> coordinateCollections(List<CargoDeliveryNeed> needs, List<CargoDeliveryNeed> staging,
            Collection<LogisticsJob> jobs, ResourceAllocationState allocations) {
        var result = new ArrayList<CargoDeliveryNeed>();
        for (var need : needs) {
            if (!(need.route() instanceof CargoDeliveryNeed.Collect collect) || !(need.payload() instanceof CargoDeliveryNeed.Material material)) {
                result.add(need); continue;
            }
            long protectedQuantity = staging.stream().flatMap(value -> value.remainingAfter(jobs, allocations).stream())
                    .filter(value -> value.route() instanceof CargoDeliveryNeed.Relocate move && move.pickup().custody().equals(collect.pickup().custody())
                            && value.payload() instanceof CargoDeliveryNeed.Material requested && requested.kind().equals(material.kind()))
                    .mapToLong(value -> ((CargoDeliveryNeed.Material) value.payload()).quantity()).sum();
            int surplus = (int) Math.max(0, material.quantity() - protectedQuantity);
            if (surplus > 0) result.add(new CargoDeliveryNeed(need.requester(), need.id(), need.route(),
                    new CargoDeliveryNeed.Material(material.kind(), surplus), need.unblocksWork()));
        }
        return List.copyOf(result);
    }
}
