package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Declared equipment sources and ordinary storage returns, shared by work domains. */
public final class EquipmentSourceAccess {
    private EquipmentSourceAccess() { }
    /** A machine's inputs and maintenance target are not ordinary tool stock.
     * Their owner must finish or return them before a work forecast can spend
     * their remaining wear. Held tools remain subject to the caller's loan check. */
    public static boolean workPortAvailable(ExactItemStack item, Collection<ProductionStationOwnerState> stations) {
        if (item.custody() instanceof InventoryCustody.Actor) return true;
        if (!(item.custody() instanceof InventoryCustody.ContainerSlot slot)) return false;
        return stations.stream().filter(station -> station.station().containerId().equals(slot.containerId()))
                .allMatch(station -> slot.slot() == station.station().outputSlot());
    }
    public static Optional<ShipmentEndpoint> pickup(EquipmentContainerMove.Source source, ExactItemStack item, FrontierBootstrap bootstrap) {
        if (!(item.custody() instanceof InventoryCustody.ContainerSlot slot) || !slot.containerId().equals(source.container().id())
                || !source.container().ownerId().equals(item.economicOwnerId())) return Optional.empty();
        return switch (source) {
            case EquipmentContainerMove.Storage storage -> ResourceStorageSelection.permitsWithdrawal(storage.container(), item.economicOwnerId(), Set.of(ResourceStorageRole.WAREHOUSE))
                    ? Optional.of(storage.container().storage().orElseThrow().endpoint()) : Optional.empty();
            case EquipmentContainerMove.StationOutput output -> {
                var spec = output.container().productionStation().orElseThrow();
                if (slot.slot() != spec.outputSlot()) yield Optional.empty();
                var facility = FrontierWorldStateSupport.settlement(bootstrap, item.economicOwnerId()).structures().stream()
                        .filter(value -> value.id().equals(spec.facilityId())).findFirst().orElseThrow();
                var service = SettlementWorkshopServicePort.forWorkplace(facility, spec.workplaceId());
                yield Optional.of(new ShipmentEndpoint.ProductionPort(item.economicOwnerId(), spec, ActorContainerItemOrder.StationPort.OUTPUT, service.exteriorApproach()));
            }
        };
    }
    /** Candidate approaches for the same exact item, slot and declared provider. */
    public static List<SurfaceAnchor> pickupContacts(EquipmentContainerMove.Source source, ShipmentEndpoint endpoint) {
        // Exact machine visits carry the one declared work contact in their endpoint.
        return endpoint instanceof ShipmentEndpoint.ProductionPort port
                ? List.of(port.station())
                : StorageInteractionStations.potential(source.surface().position(), endpoint.station());
    }

    public static boolean permits(ContainerRecord container, ExactItemStack item, ShipmentEndpoint endpoint, int slot, boolean taking) {
        if (!endpoint.settlementId().equals(item.economicOwnerId()) || !container.id().equals(endpoint.containerId()) || !container.ownerId().equals(item.economicOwnerId()) || slot < 0 || slot >= container.slotCount()) return false;
        return switch (endpoint) {
            case ShipmentEndpoint.Storage storage -> container.storage().filter(value -> value.endpoint().withStation(storage.station()).equals(storage)).isPresent()
                    && (taking ? ResourceStorageSelection.permitsWithdrawal(container, item.economicOwnerId(), Set.of(ResourceStorageRole.WAREHOUSE))
                        : ResourceStorageSelection.permits(container, item.economicOwnerId(), item.itemKind(), Set.of(ResourceStorageRole.WAREHOUSE)));
            case ShipmentEndpoint.ProductionPort port -> (taking && port.port() == ActorContainerItemOrder.StationPort.OUTPUT
                        || port.port() == ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET)
                    && container.productionStation().equals(Optional.of(port.spec())) && slot == port.spec().slot(port.port());
            default -> false;
        };
    }
    /** The declared source is already addressed by custody; do not enumerate
     * every settlement's providers just to recover that same preferred row. */
    public static Optional<EquipmentContainerMove.Storage> returning(Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, EquipmentContainerMove.Source> sources, ExactItemStack item) {
        if (item.custody() instanceof InventoryCustody.ContainerSlot slot
                && sources.get(slot.containerId()) instanceof EquipmentContainerMove.Storage storage
                && ResourceStorageSelection.permits(storage.container(), item.economicOwnerId(), item.itemKind(), Set.of(ResourceStorageRole.WAREHOUSE)))
            return Optional.of(storage);
        return returning(sources.values(), item);
    }
    public static Optional<EquipmentContainerMove.Storage> returning(Collection<EquipmentContainerMove.Source> sources, ExactItemStack item) {
        return sources.stream().filter(EquipmentContainerMove.Storage.class::isInstance).map(EquipmentContainerMove.Storage.class::cast)
                .filter(value -> ResourceStorageSelection.permits(value.container(), item.economicOwnerId(), item.itemKind(), Set.of(ResourceStorageRole.WAREHOUSE)))
                .min(Comparator.comparing((EquipmentContainerMove.Storage value) -> !(item.custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(value.container().id())))
                        .thenComparing(value -> value.container().id()));
    }
}
