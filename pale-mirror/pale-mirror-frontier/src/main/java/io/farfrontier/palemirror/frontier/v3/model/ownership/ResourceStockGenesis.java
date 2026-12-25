package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** Finite declared input and immutable physical endpoints. Initial quantity is not a HOT observation. */
public record ResourceStockGenesis(SubjectId settlement,FungibleResourceLedger resources,List<Source> sources,
        Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset> mobile,
        Map<SubjectId, OwnedActorDeclaration> personal) {
    public ResourceStockGenesis(SubjectId settlement, FungibleResourceLedger resources, List<Source> sources,
            Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset> mobile) {
        this(settlement, resources, sources, mobile, Map.of());
    }
    public ResourceStockGenesis(SubjectId settlement, FungibleResourceLedger resources, List<Source> sources) { this(settlement, resources, sources, Map.of()); }
    public record Source(ContainerRecord container,ContainerSurface surface,PhysicalCustodyLease custody) {
        public Source {
            Objects.requireNonNull(container);Objects.requireNonNull(surface);Objects.requireNonNull(custody);
            if(!surface.containerId().equals(container.id()) || !surface.fixed() || !custody.objectId().equals(container.id()) || custody.status()!=PhysicalCustodyLeaseStatus.ACQUIRED)
                throw new IllegalArgumentException("resource genesis lost its declared container/source custody");
        }
    }
    public ResourceStockGenesis {
        mobile = Map.copyOf(mobile); personal = Map.copyOf(personal);
        if (personal.size() > HumanPopulation.MAX_RESIDENTS || personal.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().id())
                || !entry.getValue().settlementId().equals(settlement) || entry.getValue().initialLocation().kind() != ActorKind.RESIDENT))
            throw new IllegalArgumentException("personal stock lost its explicit local human declaration");
        if (mobile.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().actorId()) || entry.getValue().missionId().isPresent())
                || mobile.size() > SimulationCapacity.MAX_SETTLEMENTS)
            throw new IllegalArgumentException("mobile stock producer declarations are invalid or excessive");
        Objects.requireNonNull(settlement);Objects.requireNonNull(resources);sources=List.copyOf(sources);
        if(!resources.bindings().isEmpty() || !resources.claims().isEmpty() || sources.size()>FungibleResourceLedger.MAX_ACCOUNTS
                || sources.stream().map(source->source.container().id()).distinct().count()!=sources.size()
                || sources.stream().anyMatch(source->!source.container().ownerId().equals(settlement)))
            throw new IllegalArgumentException("resource genesis is not a unique unobserved local stock declaration");
        var containers=sources.stream().map(source->source.container().id()).collect(java.util.stream.Collectors.toSet());
        var compartments = mobile.values().stream().collect(java.util.stream.Collectors.toMap(
                io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset::containerId, java.util.function.Function.identity()));
        var declaredPeople = personal;
        if(resources.accounts().values().stream().anyMatch(account -> account.custody() instanceof ResourceCustody.Actor actor
                    ? !declaredPeople.containsKey(actor.actorId()) || !(account.actorPresentation().orElse(null) instanceof ActorItemSlot.Pocket)
                    : !(account.custody() instanceof ResourceCustody.Container container)
                        || !containers.contains(container.containerId()) && !compartments.containsKey(container.containerId()))
                || resources.lots().values().stream().anyMatch(lot->!lot.economicOwnerId().equals(settlement)))
            throw new IllegalArgumentException("resource genesis stock has a foreign economic owner or undeclared endpoint");
        var endpoints=sources.stream().collect(java.util.stream.Collectors.toMap(value->value.container().id(),value->value.container()));
        for(var account:resources.accounts().values()) {
            if (account.custody() instanceof ResourceCustody.Actor) continue; // Exact declared personal pocket validated above.
            var custody=(ResourceCustody.Container)account.custody();
            if (endpoints.containsKey(custody.containerId())) endpoints.get(custody.containerId()).compartmentLayout().slots(custody.section());
            else if (!custody.section().equals(ContainerSectionId.STOCK)) throw new IllegalArgumentException("mobile genesis has no declared non-stock compartment");
        }
        for (var asset : compartments.values()) {
            var quantities = new HashMap<String, Integer>();
            for (var account : resources.accounts().values()) if (account.custody().equals(new ResourceCustody.Container(asset.containerId())))
                account.lotQuantities().forEach((lot, count) -> quantities.merge(resources.lots().get(lot).itemKind(), count, Math::addExact));
            if (quantities.values().stream().mapToInt(count -> Math.ceilDiv(count, 64)).sum() > asset.stackSlots())
                throw new IllegalArgumentException("mobile genesis exceeds its finite declared capacity");
        }
    }
    public ResourceStockState initial(WorldId world) {
        var owner=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.RESOURCE_CUSTODY,settlement);
        return ResourceStockState.fresh(owner,resources,Map.of(new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,settlement),Set.of(ActorActivityKind.GUARD),
                new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY,settlement),Set.of(ActorActivityKind.MEAL, ActorActivityKind.PRODUCTION),
                new CanonicalOwnerId(world,CanonicalOwnerId.Kind.CULTIVATION,settlement),Set.of(ActorActivityKind.FIELD_HARVEST),
                new CanonicalOwnerId(world,CanonicalOwnerId.Kind.FORESTRY,settlement),Set.of(ActorActivityKind.FORESTRY),
                new CanonicalOwnerId(world,CanonicalOwnerId.Kind.EXTRACTION,settlement),Set.of(ActorActivityKind.EXTRACTION),
                new CanonicalOwnerId(world,CanonicalOwnerId.Kind.CLINICAL,settlement),Set.of(ActorActivityKind.CLINICAL_CARE),
                new CanonicalOwnerId(world,CanonicalOwnerId.Kind.LOGISTICS,settlement),Set.of(ActorActivityKind.COURIER),
                new CanonicalOwnerId(world,CanonicalOwnerId.Kind.TRANSPORT,settlement),Set.of(ActorActivityKind.GROUP_MEMBER)),
                ResourceStockSources.fresh(sources.stream().map(source -> ResourceStockSource.fresh(owner, source.container().id())).toList()),
                mobile.values().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                    io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset::containerId, java.util.function.Function.identity())));
    }
    public boolean admits(ResourceCargoChange.Admit admission, WorldId world) {
        if (!admission.target().equals(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, settlement))) return false;
        if (admission.permit().attachedContainer().isPresent() && Optional.ofNullable(mobile.get(admission.permit().actor()))
                .filter(asset -> asset.containerId().equals(admission.permit().attachedContainer().orElseThrow())).isEmpty()) return false;
        if (admission.role() == ResourceCargoChange.Role.DESTINATION && admission.permit().receipt() instanceof ResourceCargoPermit.Carried)
            return admission.permit().carrier().controller().subject().equals(settlement);
        var endpoint = admission.role() == ResourceCargoChange.Role.SOURCE ? admission.permit().pickup() : admission.permit().receiving();
        return sources.stream().anyMatch(source -> source.container().id().equals(endpoint.containerId())
                && source.container().storage().filter(storage -> storage.endpoint().withStation(endpoint.station()).equals(endpoint)).isPresent()
                && io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(endpoint.station(), source.surface().position())
                && (admission.role() == ResourceCargoChange.Role.SOURCE
                    ? ResourceStorageSelection.permitsWithdrawal(source.container(), settlement, Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))
                    : ResourceStorageSelection.permits(source.container(), settlement, admission.permit().claim().itemKind(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))));
    }
    public boolean admits(ResourceStockLayout layout,WorldId world) {
        var source=layout.source();
        if(!source.world().equals(world))return false;
        return switch(source) {
            case ResourceStockLayout.Actor actor -> actor.authority().body().owner().world().equals(world);
            case ResourceStockLayout.Attached attached -> Optional.ofNullable(mobile.get(attached.carrier().body().actorId()))
                    .filter(asset -> asset.containerId().equals(attached.custody().containerId()) && asset.stackSlots() == attached.slots()).isPresent();
            case ResourceStockLayout.Container container -> container.stock().subject().equals(settlement)
                && sources.stream().anyMatch(declared->declared.container().id().equals(container.custody().containerId()) && declared.custody().equals(container.authority())
                    && layout.observed().stream().allMatch(stack->stack.address() instanceof PhysicalStackAddress.ContainerSlot slot
                        && slot.slot().containerId().equals(container.custody().containerId())
                        && declared.container().compartmentLayout().slots(container.custody().section()).contains(slot.slot().slot())));
        };
    }
    public boolean admits(ResourceStockColdChange change, WorldId world) {
        if (!change.target().equals(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, settlement))) return false;
        return switch (change) {
            case ResourceStockColdChange.Consume ignored -> true;
            case ResourceStockColdChange.MobileTransfer transfer -> transfer.asset().equals(mobile.get(transfer.donor().id()));
            case ResourceStockColdChange.Transfer transfer -> admitsCarrier(transfer.order()) && sources.stream().anyMatch(source -> source.container().id().equals(transfer.source().container())
                    && ResourceStockTransferScope.permits(source, settlement, transfer.order())
                    && transfer.capacity().map(value -> value.layout().equals(source.container().compartmentLayout())).orElse(transfer.order().direction() == ActorContainerItemOrder.Direction.TAKE));
        };
    }
    public boolean admits(ResourceStockChange.Transfer transfer, WorldId world) {
        return transfer.target().equals(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, settlement))
                && transfer.order() instanceof ActorContainerItemOrder order && admitsCarrier(order)
                && (transfer.mobile().map(source -> Optional.ofNullable(mobile.get(source.source().carrier().body().actorId()))
                        .filter(asset -> asset.containerId().equals(source.source().custody().containerId()) && asset.stackSlots() == source.source().slots()).isPresent())
                    .orElseGet(() -> sources.stream().anyMatch(source -> ResourceStockTransferScope.permits(source, settlement, order))));
    }
    private boolean admitsCarrier(ActorContainerItemOrder order) {
        if (!(order.actorSlot() instanceof ActorItemSlot.AttachedStorage attached)) return true;
        return Optional.ofNullable(mobile.get(order.actorId())).filter(asset -> asset.containerId().equals(attached.containerId())).isPresent();
    }
    public boolean admits(ResourceStockSourceChange change, WorldId world) {
        return change.target().equals(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, settlement))
                && sources.stream().anyMatch(source -> source.container().id().equals(change.expected().container())
                    && (!(change instanceof ResourceStockSourceChange.ColdHeld held) || source.container().compartmentLayout().equals(held.claim().capacity().layout())
                        && io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(held.claim().endpoint().station(), source.surface().position())
                        && (held.claim().endpoint() instanceof ShipmentEndpoint.ProductionPort
                            ? EquipmentSourceAccess.permits(source.container(), held.claim().item(), held.claim().endpoint(), held.claim().slot(),
                                held.claim().direction() == ActorContainerItemOrder.Direction.TAKE)
                            : source.container().storage().isPresent()
                                && source.container().storage().orElseThrow().endpoint().withStation(held.claim().endpoint().station()).equals(held.claim().endpoint())
                                && (held.claim().direction() == ActorContainerItemOrder.Direction.TAKE
                                    ? ResourceStorageSelection.permitsWithdrawal(source.container(), settlement, Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))
                                    : ResourceStorageSelection.permits(source.container(), settlement, held.claim().item().itemKind(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))))))
                && (!(change instanceof ResourceStockSourceChange.Loaded loaded) || loaded.layouts().stream().allMatch(layout -> admits(layout, world)))
                && (!(change instanceof ResourceStockSourceChange.Stored stored) || stored.layouts().stream().allMatch(layout -> admits(layout, world)));
    }
    public boolean admits(StationStockUse use, WorldId world) {
        return use.producer().world().equals(world) && sources.stream().anyMatch(source -> source.container().ownerId().equals(settlement)
                && source.container().productionStation().equals(Optional.of(use.station())));
    }
    public boolean admits(ResourceStockNativeEffect effect,WorldId world) {
        if (effect instanceof PlayerStockContainerMove move) {
            var container=move.source();
            return container.stock().world().equals(world) && container.stock().subject().equals(settlement)
                    && sources.stream().anyMatch(declared -> declared.container().id().equals(container.custody().containerId())
                        && declared.custody().equals(container.authority())
                        && declared.container().compartmentLayout().sections().containsKey(container.custody().section())
                        && move.after().stream().allMatch(stack -> stack.address() instanceof PhysicalStackAddress.ContainerSlot address
                            && declared.container().compartmentLayout().slots(container.custody().section()).contains(address.slot().slot())));
        }
        if (effect instanceof StationStockNative station) return admits(station.use(), world)
                && sources.stream().anyMatch(source -> source.custody().equals(station.authority().authority()) && source.container().id().equals(station.use().station().containerId()));
        if(!(effect instanceof ResourceStockNativeEffect.GroundHandoff handoff)
                || !(handoff.destination() instanceof ResourceStockNativeEffect.ContainerDestination destination))return true;
        var container=destination.authority();
        return container.stock().world().equals(world) && container.stock().subject().equals(settlement)
                && sources.stream().anyMatch(declared->declared.container().id().equals(container.custody().containerId())
                    && declared.custody().equals(container.authority())
                    && declared.container().compartmentLayout().sections().containsKey(container.custody().section())
                    && destination.slots().stream().allMatch(slot->slot.address() instanceof PhysicalStackAddress.ContainerSlot address
                        && address.slot().containerId().equals(container.custody().containerId())
                        && declared.container().compartmentLayout().slots(container.custody().section()).contains(address.slot().slot())));
    }
}
