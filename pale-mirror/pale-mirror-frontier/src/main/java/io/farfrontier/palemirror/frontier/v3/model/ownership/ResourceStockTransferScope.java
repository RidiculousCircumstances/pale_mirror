package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import java.util.*;

/** Declared warehouse and production ports, shared by COLD and native transfers.
 * This validates one selected interaction; it never selects work, stock or a port. */
public final class ResourceStockTransferScope {
    private static final Set<ResourceStorageRole> STORES = Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER);
    private ResourceStockTransferScope() { }
    public static void require(ResourceStockChange.Borrow access, ActorResourceItemOrder instruction) {
        if (access.activity().execution().activityKind() != ActorActivityKind.PRODUCTION) {
            new ActorSupplyVisit(access.activity().execution(), access.target().subject(), instruction, Optional.empty());
            return;
        }
        if (!(instruction instanceof ActorContainerItemOrder order) || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                || !access.activity().execution().actorId().equals(order.actorId())
                || !access.activity().execution().activityOwnerId().equals(order.ownerId())
                || access.activity().controller().kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY
                || !access.activity().controller().subject().equals(access.target().subject())
                || portion.claimId().isPresent() || portion.delegation().isPresent() || order.actorSlot() instanceof ActorItemSlot.AttachedStorage
                || !(order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleContainer
                    || order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation))
            throw new IllegalArgumentException("production transfer lost its actual work grant or declared personal/container ports");
        var personal = new ResourceCustody.Actor(order.actorId());
        if (!(order.direction() == ActorContainerItemOrder.Direction.TAKE ? portion.destinationCustody() : portion.sourceCustody()).equals(personal))
            throw new IllegalArgumentException("production transfer names another resident's inventory");
        container(order);
    }
    public static ResourceCustody.Container container(ActorContainerItemOrder order) {
        var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        var endpoint = order.direction() == ActorContainerItemOrder.Direction.TAKE ? portion.sourceCustody() : portion.destinationCustody();
        if (!(endpoint instanceof ResourceCustody.Container custody) || !custody.containerId().equals(order.containerEndpoint().containerId()))
            throw new IllegalArgumentException("resource transfer changed its declared container custody");
        return custody;
    }
    public static boolean permits(ResourceStockGenesis.Source source, SubjectId owner, ActorContainerItemOrder order) {
        var record = source.container(); var custody = container(order);
        if (!record.ownerId().equals(owner) || !record.id().equals(custody.containerId())
                || !BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(order.station(), source.surface().position())) return false;
        return switch (order.containerEndpoint()) {
            case ActorContainerItemOrder.ContainerEndpoint.FungibleContainer ignored -> record.storage().filter(policy -> policy.endpoint().custody().equals(custody)).isPresent()
                    && (order.direction() == ActorContainerItemOrder.Direction.TAKE ? ResourceStorageSelection.permitsWithdrawal(record, owner, STORES)
                        : ResourceStorageSelection.permits(record, owner, order.portion().itemKind(), STORES));
            case ActorContainerItemOrder.ContainerEndpoint.FungibleStation station -> record.productionStation().equals(Optional.of(station.spec()))
                    && station.spec().custody(station.port()).equals(custody) && station.spec().workerStation().equals(order.station());
            default -> false;
        };
    }
}
