package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** An absent actor interacting with an actual native fixed container. The
 * ordinary activity loan and native prepare/observe/close protocol still own
 * this transfer. Only the container has physical stack bindings. */
public record ResourceStockSourceTransfer(CanonicalOwnerId target, OwnerOperationId operation, ResourceStockChange.Borrow access,
        ResourceStockColdChange.Actor actor, ActorContainerItemOrder order, ResourceStockSource source,
        ResourceStockLayout.Container authority, ContainerCompartmentLayout layout, Set<Integer> individualSlots,
        Optional<CustodyAccount> containerBefore, Optional<CustodyAccount> actorBefore, List<PhysicalStackBinding> bindings)
        implements ResourceStockChange.Prepared {
    public ResourceStockSourceTransfer {
        Objects.requireNonNull(target);Objects.requireNonNull(operation);Objects.requireNonNull(access);Objects.requireNonNull(actor);Objects.requireNonNull(order);
        Objects.requireNonNull(source);Objects.requireNonNull(authority);Objects.requireNonNull(layout);Objects.requireNonNull(containerBefore);Objects.requireNonNull(actorBefore);
        individualSlots=Set.copyOf(individualSlots);bindings=List.copyOf(bindings);
        var exactSlots=individualSlots;
        var carried = order.actorSlot() instanceof ActorItemSlot.AttachedStorage attached
                ? new ResourceCustody.Container(attached.containerId()) : new ResourceCustody.Actor(actor.id());
        ResourceStockTransferScope.require(access,order);
        if(!target.equals(access.target()) || !operation.producer().equals(access.client()) || operation.kind()!=OwnerOperationId.Kind.RESOURCE_TRANSFER
                || !source.owner().equals(target) || source.phase()!=ResourceStockSource.Phase.HOT || !source.container().equals(order.containerEndpoint().containerId())
                || !actor.id().equals(order.actorId()) || !actor.id().equals(access.activity().execution().actorId())
                || !actor.state().body().owner().world().equals(target.world()) || !actor.state().body().location().supportingSurface().equals(order.station())
                || !authority.stock().equals(target) || !authority.custody().containerId().equals(source.container())
                || !containerCustody(order).equals(authority.custody())
                || containerBefore.filter(value -> !value.id().equals(containerAccount(order)) || !value.custody().equals(authority.custody())).isPresent()
                || actorBefore.filter(value -> !value.id().equals(actorAccount(order)) || !value.custody().equals(carried)).isPresent()
                || !(order.actorSlot() instanceof ActorItemSlot.Pocket || order.actorSlot() instanceof ActorItemSlot.AttachedStorage)
                || order.actorSlot() instanceof ActorItemSlot.AttachedStorage && actor.state().body().location().kind() != ActorKind.PACK_ANIMAL
                || individualSlots.stream().anyMatch(slot -> slot<0 || slot>=layout.capacity())
                || bindings.size()>27 || bindings.stream().map(PhysicalStackBinding::address).distinct().count()!=bindings.size()
                || bindings.stream().anyMatch(binding -> !binding.accountId().equals(containerAccount(order)) || binding.authorityEpoch()!=authority.epoch()
                    || !(binding.address() instanceof PhysicalStackAddress.ContainerSlot slot) || !slot.slot().containerId().equals(source.container())
                    || !layout.slots(authority.custody().section()).contains(slot.slot().slot()) || exactSlots.contains(slot.slot().slot())))
            throw new IllegalArgumentException("native source transfer lost its absent actor, fixed compartment or complete preimage");
    }
    @Override public Set<SubjectId> accounts() { return Set.of(containerAccount(order),actorAccount(order)); }
    public static SubjectId containerAccount(ActorContainerItemOrder order) {
        var part=(ActorContainerItemOrder.Portion.Fungible)order.portion();
        return order.direction()==ActorContainerItemOrder.Direction.TAKE?part.sourceAccountId():part.destinationAccountId();
    }
    public static SubjectId actorAccount(ActorContainerItemOrder order) {
        var part=(ActorContainerItemOrder.Portion.Fungible)order.portion();
        return order.direction()==ActorContainerItemOrder.Direction.TAKE?part.destinationAccountId():part.sourceAccountId();
    }
    private static ResourceCustody containerCustody(ActorContainerItemOrder order) {
        var part=(ActorContainerItemOrder.Portion.Fungible)order.portion();
        return order.direction()==ActorContainerItemOrder.Direction.TAKE?part.sourceCustody():part.destinationCustody();
    }
    public void requirePreimage(FungibleResourceLedger resources) {
        if(!containerBefore.equals(Optional.ofNullable(resources.accounts().get(containerAccount(order))))
                || !actorBefore.equals(Optional.ofNullable(resources.accounts().get(actorAccount(order))))
                || !new HashSet<>(bindings).equals(new HashSet<>(resources.bindingsAtAccount(containerAccount(order)))))
            throw new IllegalArgumentException("native source transfer changed its actual source or personal cargo");
        order.requireSourceEvidence(resources);
        after(resources); // preview real capacity and quantity arithmetic before native mutation
    }
    private FungibleResourceLedger released(FungibleResourceLedger resources) {
        var next=containerBefore.isPresent()?resources.releaseBindings(containerAccount(order),authority.epoch()):resources;
        return order.actorSlot() instanceof ActorItemSlot.AttachedStorage attached
                ? ActorCarriedResources.releaseSavedAttachedBindings(next, actorAccount(order), actor.state(), actor.vacancy(), attached.containerId())
                : ActorCarriedResources.releaseSavedBindings(next,actorAccount(order),actor.state(),actor.vacancy());
    }
    public List<FungiblePhysicalObservation.Stack> before() {
        return bindings.stream().map(binding -> new FungiblePhysicalObservation.Stack(binding.address(),binding.itemKind(),binding.quantity())).toList();
    }
    public List<FungiblePhysicalObservation.Stack> after(FungibleResourceLedger resources) {
        var next=released(resources).transferActorOrderCold(order);var account=next.accounts().get(containerAccount(order));
        if(order.direction()==ActorContainerItemOrder.Direction.TAKE) {
            var decrements=new HashMap<Integer,Integer>();
            for(var slice:MaterialSourceSelection.select(resources,order))decrements.merge(((PhysicalStackAddress.ContainerSlot)slice.address()).slot().slot(),slice.moved(),Math::addExact);
            var remaining=new ArrayList<FungiblePhysicalObservation.Stack>();
            for(var binding:bindings) {
                int slot=((PhysicalStackAddress.ContainerSlot)binding.address()).slot().slot();int count=binding.quantity()-decrements.getOrDefault(slot,0);
                if(count>0)remaining.add(new FungiblePhysicalObservation.Stack(binding.address(),binding.itemKind(),count));
            }
            return List.copyOf(remaining);
        }
        var quantities=new TreeMap<String,Integer>();
        if(account!=null)account.lotQuantities().forEach((id,count) -> quantities.merge(next.lots().get(id).itemKind(),count,Math::addExact));
        var old=new HashMap<Integer,FungibleContainerLayout.Stack>();
        for(var binding:bindings)old.put(((PhysicalStackAddress.ContainerSlot)binding.address()).slot().slot(),new FungibleContainerLayout.Stack(binding.itemKind(),binding.quantity()));
        var allowed=new HashSet<>(layout.slots(authority.custody().section()));
        if(order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station)allowed.retainAll(station.spec().slots(station.port()));
        var unavailable=new HashSet<>(individualSlots);var held=new HashSet<Integer>();
        for(int i=0;i<layout.capacity();i++) {
            if(!layout.slots(authority.custody().section()).contains(i))unavailable.add(i);
            else if(!allowed.contains(i))held.add(i);
        }
        return new FungibleContainerLayout(old).project(quantities,layout.capacity(),unavailable,held).entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(source.container(),entry.getKey())),
                        entry.getValue().itemKind(),entry.getValue().quantity())).toList();
    }
    public FungibleResourceLedger apply(FungibleResourceLedger resources, List<FungiblePhysicalObservation.Stack> observed) {
        requirePreimage(resources);var after=after(resources);
        if(!new HashSet<>(after).equals(new HashSet<>(observed)))throw new IllegalArgumentException("native source transfer has another physical postimage");
        var next=released(resources).transferActorOrderCold(order);var account=containerAccount(order);
        if(next.accounts().containsKey(account))next=next.rebind(account,authority.epoch(),FungiblePhysicalObservation.bind(next,account,authority.epoch(),after));
        return next;
    }
}
