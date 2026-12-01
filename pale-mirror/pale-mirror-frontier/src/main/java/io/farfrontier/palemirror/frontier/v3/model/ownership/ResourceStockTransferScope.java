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
    /** Admission to a trip proves canonical stock, claims and the nominal
     * compartment. Native layout readiness belongs to the eventual transfer,
     * after the admitted visit obtains its current physical source witness. */
    public static void requireSourcePlanningEvidence(ResourceStockState stock, ActorResourceItemOrder instruction) {
        if (!(instruction instanceof ActorContainerItemOrder order)
                || order.direction() != ActorContainerItemOrder.Direction.TAKE
                || !(order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation endpoint)) {
            instruction.requireSourceEvidence(stock.resources()); return;
        }
        var account = stock.resources().requireActorOrderSource(order);
        if (!stock.allocations().permitsStationPickup(stock.owner(), order))
            throw new IllegalArgumentException("machine pickup would withdraw committed station inputs");
        if (!account.custody().equals(endpoint.spec().custody(endpoint.port())))
            throw new IllegalArgumentException("machine pickup changed its declared canonical compartment");
        var source = stock.sources().containers().get(endpoint.containerId());
        if (source == null || !source.owner().equals(stock.owner()))
            throw new IllegalArgumentException("machine pickup lacks its current source owner");
        if (source.permitsCold() && !stock.resources().bindingsAtAccount(account.id()).isEmpty())
            throw new IllegalArgumentException("COLD machine pickup still has native bindings");
        if (!source.permitsCold() && source.phase() != ResourceStockSource.Phase.HOT && source.phase() != ResourceStockSource.Phase.LOADING)
            throw new IllegalArgumentException("machine pickup source cannot admit a visit");
    }

    public static void require(ResourceStockChange.Borrow access, ActorResourceItemOrder instruction) {
        // This is the closed admission composition. The common transfer below
        // validates personal custody/ports and never looks up any domain's jobs.
        switch (access.activity().execution().activityKind()) {
            case MEAL, GUARD -> { new ActorSupplyVisit(access.activity().execution(), access.target().subject(), instruction, Optional.empty()); return; }
            case TRADE_TRANSPORT -> requireTradeContainer(access, instruction);
            case GROUP_MEMBER -> requireGroupContainer(access, instruction);
            case COURIER -> requirePersonalContainer(access, instruction, CanonicalOwnerId.Kind.LOGISTICS, true);
            case PRODUCTION -> requirePersonalContainer(access, instruction, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, true);
            case EXTRACTION -> requirePersonalContainer(access, instruction, CanonicalOwnerId.Kind.EXTRACTION, false);
            case FORESTRY -> requirePersonalContainer(access, instruction, CanonicalOwnerId.Kind.FORESTRY, false);
            case CLINICAL_CARE -> requirePersonalContainer(access, instruction, CanonicalOwnerId.Kind.CLINICAL, false);
            case FIELD_HARVEST -> requirePersonalContainer(access, instruction, CanonicalOwnerId.Kind.CULTIVATION, false);
            default -> throw new IllegalArgumentException("unregistered resource transfer activity");
        }
    }
    private static void requireGroupContainer(ResourceStockChange.Borrow access, ActorResourceItemOrder instruction) {
        if (!(instruction instanceof ActorContainerItemOrder order) || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                || access.activity().controller().kind() != CanonicalOwnerId.Kind.TRANSPORT
                || !order.actorId().equals(access.activity().execution().actorId()) || !order.ownerId().equals(access.activity().execution().activityOwnerId())
                || !(order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleContainer
                    || order.direction() == ActorContainerItemOrder.Direction.TAKE
                        && order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station
                        && station.port() == ActorContainerItemOrder.StationPort.OUTPUT
                        && (portion.claimId().isEmpty() || access.consumption().filter(slice -> slice.use().id().equals(order.ownerId())
                            && slice.account().equals(portion.sourceAccountId()) && portion.claimId().equals(Optional.of(slice.executionClaim()))
                            && slice.lots().equals(portion.lotQuantities())).isPresent()))
                || portion.delegation().isPresent() || !(order.actorSlot() instanceof ActorItemSlot.AttachedStorage || order.actorSlot() instanceof ActorItemSlot.Pocket))
            throw new IllegalArgumentException("group cargo or provisions lost their exact participant, mission or compartment");
        var carried = order.actorSlot() instanceof ActorItemSlot.AttachedStorage attached ? new ResourceCustody.Container(attached.containerId()) : new ResourceCustody.Actor(order.actorId());
        if (!(order.direction() == ActorContainerItemOrder.Direction.TAKE ? portion.destinationCustody() : portion.sourceCustody()).equals(carried))
            throw new IllegalArgumentException("group transfer changed its exact carrying compartment");
        container(order);
    }
    private static void requirePersonalContainer(ResourceStockChange.Borrow access, ActorResourceItemOrder instruction,
            CanonicalOwnerId.Kind controller, boolean stationPorts) {
        if (!(instruction instanceof ActorContainerItemOrder order) || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                || !access.activity().execution().actorId().equals(order.actorId())
                || !access.activity().execution().activityOwnerId().equals(order.ownerId())
                || access.activity().controller().kind() != controller
                || !access.activity().controller().subject().equals(access.target().subject())
                || portion.claimId().isPresent() || portion.delegation().isPresent() || order.actorSlot() instanceof ActorItemSlot.AttachedStorage
                || !(order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleContainer
                    || stationPorts && order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation))
            throw new IllegalArgumentException("personal transfer lost its actual work grant or declared container ports");
        var personal = new ResourceCustody.Actor(order.actorId());
        if (!(order.direction() == ActorContainerItemOrder.Direction.TAKE ? portion.destinationCustody() : portion.sourceCustody()).equals(personal))
            throw new IllegalArgumentException("personal transfer names another resident's inventory");
        container(order);
    }
    private static void requireTradeContainer(ResourceStockChange.Borrow access, ActorResourceItemOrder instruction) {
        if (!(instruction instanceof ActorContainerItemOrder order) || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                || access.activity().controller().kind() != CanonicalOwnerId.Kind.TRADE || !access.client().equals(access.activity().controller())
                || !access.activity().execution().actorId().equals(order.actorId()) || !access.activity().execution().activityOwnerId().equals(order.ownerId())
                || order.actorSlot() instanceof ActorItemSlot.AttachedStorage || portion.delegation().isPresent()
                || !(order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleContainer))
            throw new IllegalArgumentException("trade visit lost its declared carrier or warehouse port");
        var personal = new ResourceCustody.Actor(order.actorId());
        if (!(order.direction() == ActorContainerItemOrder.Direction.TAKE ? portion.destinationCustody() : portion.sourceCustody()).equals(personal))
            throw new IllegalArgumentException("trade visit names another carrier's inventory");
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
                    && station.spec().custody(station.port()).equals(custody) && ProductionInteractionStations.permits(station.spec(), order.station());
            default -> false;
        };
    }
}
