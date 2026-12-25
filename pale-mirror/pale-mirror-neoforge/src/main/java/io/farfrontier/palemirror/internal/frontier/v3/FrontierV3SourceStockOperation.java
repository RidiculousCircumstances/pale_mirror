package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** Native half of an absent actor's ordinary stock transfer. */
final class FrontierV3SourceStockOperation {
    private FrontierV3SourceStockOperation() { }
    static ResourceStockSourcePreparation request(ServerLevel level, FrontierV3SecurityOwners.Bindings bindings,
            FrontierV3SecurityOwners.ResourceHandle resource, CanonicalOwnerId client, ResourceStockChange.Borrow access,
            ActorContainerItemOrder order, ResourceStockColdChange.Actor actor) {
        var stock=resource.state().orElse(null);var installed=resource.sources.get(order.containerEndpoint().containerId());
        var source=stock==null?null:stock.sources().containers().get(order.containerEndpoint().containerId());
        if(source==null || installed==null || source.phase()!=ResourceStockSource.Phase.HOT || !stock.accepted(access))return ResourceStockSourcePreparation.waiting();
        var occupied=new HashSet<Integer>();
        for(var item:bindings.containerEquipment(source.container())) {
            var state=item.state().orElse(null);if(state==null || item.failed())return ResourceStockSourcePreparation.waiting();
            if(!state.retired() && state.item().custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(source.container()))occupied.add(slot.slot());
        }
        var part=(ActorContainerItemOrder.Portion.Fungible)order.portion();
        var custody=(ResourceCustody.Container)(order.direction()==ActorContainerItemOrder.Direction.TAKE?part.sourceCustody():part.destinationCustody());
        var ledger=stock.resources();
        try {
            var preparation = ResourceStockSourcePreparation.preview(() -> {
                var request=new ResourceStockSourceTransfer(resource.owner,new OwnerOperationId(client,OwnerOperationId.Kind.RESOURCE_TRANSFER,
                    stock.operationSequences().getOrDefault(new ResourceStockState.Requester(client,OwnerOperationId.Kind.RESOURCE_TRANSFER),0L)+1),access,actor,order,source,
                    new ResourceStockLayout.Container(resource.owner,custody,installed.custody()),installed.container().compartmentLayout(),occupied,
                    Optional.ofNullable(ledger.accounts().get(ResourceStockSourceTransfer.containerAccount(order))),Optional.ofNullable(ledger.accounts().get(ResourceStockSourceTransfer.actorAccount(order))),
                    ledger.bindingsAtAccount(ResourceStockSourceTransfer.containerAccount(order)));
                request.requirePreimage(ledger);
                return request;
            });
            if (preparation.unavailable()) {
                preparationWait(level, resource, access, order, "CAPACITY_UNAVAILABLE", "current stock exceeds available container slots");
                return preparation;
            }
            var request = preparation.request().orElseThrow();
            if (FrontierV3SourceStockOperation.prepare(level,installed,request,request.after(ledger)).isPresent()) return preparation;
            return preparationWait(level, resource, access, order, "PHYSICAL_TARGET_NOT_READY", "");
        } catch(IllegalArgumentException unavailable) {
            return preparationWait(level, resource, access, order, "PLAN_REJECTED", Objects.toString(unavailable.getMessage(), ""));
        }
    }
    private static ResourceStockSourcePreparation preparationWait(ServerLevel level, FrontierV3SecurityOwners.ResourceHandle resource,
            ResourceStockChange.Borrow access, ActorContainerItemOrder order, String reason, String detail) {
        var scope = FrontierV3ActivityTrace.scope(level, resource.owner.subject());
        if (io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(scope))
            io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, access.activity().execution(), "stock-source-preparation",
                    io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION, reason.equals("CAPACITY_UNAVAILABLE") ? "REJECTED" : "WAITING", reason,
                    order.containerEndpoint().containerId().value(), level.getGameTime(), resource.state().orElseThrow().revision(), "NATIVE_SOURCE",
                    Map.of("direction", order.direction().name(), "item", order.portion().itemKind(), "detail", detail.substring(0, Math.min(240, detail.length()))));
        return ResourceStockSourcePreparation.waiting();
    }
    static Optional<FrontierV3OwnedStockOperation.Attempt> prepare(ServerLevel level, ResourceStockGenesis.Source source,
            ResourceStockSourceTransfer request, List<FungiblePhysicalObservation.Stack> after) {
        if(!source.custody().equals(request.authority().authority()) || !source.container().compartmentLayout().equals(request.layout())
                || !ResourceStockTransferScope.permits(source,request.target().subject(),request.order()))return Optional.empty();
        var point=source.surface().position();var at=new BlockPos(point.x(),point.y(),point.z());
        if(!FrontierV3LoadedWorld.ready(level,at))return Optional.empty();
        var physical=FrontierV3FixedContainerProviders.inspect(level,at,source.container()).filter(FrontierV3PhysicalContainer::declared).orElse(null);
        if(physical==null)return Optional.empty();
        var slots=new HashSet<>(request.layout().slots(request.authority().custody().section()));slots.removeAll(request.individualSlots());
        var before=image(request.before());var next=image(after);
        if(next.values().stream().anyMatch(stack -> stack.getCount()>Math.min(stack.getMaxStackSize(),physical.inventory().getMaxStackSize())))return Optional.empty();
        var writes=FrontierV3PersistentHosts.exactMenuMove(level);
        return Optional.of(new FrontierV3OwnedStockOperation.Attempt(List.of(physical.persistence().get()),
                () -> (writes==null || !writes.disrupting(source.container().id())) && matches(physical.inventory(),slots,before),
                FrontierV3NativeEffect.observed(() -> {
                    for(int slot:slots)physical.inventory().setItem(slot,next.getOrDefault(slot,ItemStack.EMPTY).copy());
                    physical.inventory().setChanged();return matches(physical.inventory(),slots,next);
                }),() -> matches(physical.inventory(),slots,next)));
    }
    private static Map<Integer,ItemStack> image(List<FungiblePhysicalObservation.Stack> rows) {
        var image=new HashMap<Integer,ItemStack>();
        for(var row:rows)image.put(((PhysicalStackAddress.ContainerSlot)row.address()).slot().slot(),FrontierV3FungibleItemStacks.stack(row.itemKind(),row.quantity()));
        return image;
    }
    private static boolean matches(Container inventory,Set<Integer> slots,Map<Integer,ItemStack> image) {
        for(int slot:slots)if(!ItemStack.matches(inventory.getItem(slot),image.getOrDefault(slot,ItemStack.EMPTY)))return false;
        return true;
    }
}
