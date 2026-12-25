package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** Ordinary player/merge/hopper callbacks retain their real native behaviour.
 * A callback retries admission; it cannot spend before the owner replies. */
final class FrontierV3OwnedGroundCallbacks {
    static boolean player(ServerLevel level,FrontierV3OwnedStockNative service,ItemEntity entity,Inventory inventory,ItemStack stack) {
        var source=service.source(entity);if(source==null || stack!=entity.getItem() || !(inventory.player instanceof ServerPlayer player))return false;
        if(!FrontierV3OwnedStockNativeEffects.matches(stack,source.binding()))return false;
        int amount=player.hasInfiniteMaterials()?stack.getCount():Math.min(stack.getCount(),FrontierV3GroundPlayerPickup.capacity(inventory,stack));
        if(amount==0)return false;
        var resources=source.owner().state().orElseThrow().resources();
        var lots=SourceStockDepartureSelection.unclaimedDepartures(resources,source.account(),Map.of(source.binding().itemKind(),amount));
        var effect=new ResourceStockNativeEffect.GroundExit(source.account(),source.binding(),source.incarnation(),ResourceStockNativeEffect.Exit.PLAYER_PICKUP,
                Optional.of(player.getUUID()),lots,Optional.empty());
        var channel=service.begin(source.owner(),effect);if(!service.ready(channel) || !channel.effect.equals(effect) || channel.cancelling || channel.denied)return false;
        var port=amount==stack.getCount()?FrontierV3OperationEntityColumns.current(level,entity.chunkPosition()).orElse(null):FrontierV3OperationEntityParticipant.nativeObject(entity);
        if(port==null)return false;
        var ports=List.of(port,FrontierV3OperationPlayers.current(player));var before=stack.copy();var chunk=entity.chunkPosition();var added=new boolean[1];
        var attempt=new FrontierV3OwnedStockOperation.Attempt(ports,
                ()->!channel.cancelling && !channel.denied && playerEligible(level,effect) && entity.getItem()==stack && ItemStack.matches(before,stack) && chunk.equals(entity.chunkPosition()),
                FrontierV3NativeEffect.observed(()-> {
                    added[0]=inventory.add(stack);
                    if(stack.getCount()!=before.getCount()-amount)return false;
                    if(stack.isEmpty())FrontierV3GroundItemDestruction.discardConsumed(entity);return true;
                }),()->stack.getCount()==before.getCount()-amount && (amount!=before.getCount() || entity.isRemoved()));
        service.execute(level,channel,FrontierV3OwnedStockNative.declaration(channel.request,ports),Optional.of(attempt));return added[0];
    }
    static boolean merge(ServerLevel level,FrontierV3OwnedStockNative service,ItemEntity destination,ItemStack destinationStack,
            ItemEntity source,ItemStack sourceStack,Runnable nativeMerge) {
        if(!FrontierV3OwnedGroundAddress.declared(source) || !FrontierV3OwnedGroundAddress.declared(destination))return false;
        var from=service.source(source);var to=service.source(destination);
        if(from==null || to==null || !from.owner().owner.equals(to.owner().owner)
                || source.getItem()!=sourceStack || destination.getItem()!=destinationStack
                || !FrontierV3OwnedStockNativeEffects.matches(sourceStack,from.binding()) || !FrontierV3OwnedStockNativeEffects.matches(destinationStack,to.binding())
                || !ItemStack.isSameItemSameComponents(sourceStack,destinationStack)
                || sourceStack.getCount()+destinationStack.getCount()>Math.min(64,destinationStack.getMaxStackSize()))return false;
        var effect=new ResourceStockNativeEffect.GroundHandoff(from.account(),from.binding(),from.incarnation(),
                new ResourceStockNativeEffect.GroundDestination(to.account(),to.binding(),to.incarnation()));
        var channel=service.begin(from.owner(),effect);if(!service.ready(channel) || !channel.effect.equals(effect) || channel.cancelling || channel.denied)return false;
        var column=FrontierV3OperationEntityColumns.current(level,source.chunkPosition()).orElse(null);if(column==null)return false;
        var ports=List.of(column,FrontierV3OperationEntityParticipant.nativeObject(destination));var chunk=source.chunkPosition();
        int total=from.binding().quantity()+to.binding().quantity();
        var attempt=new FrontierV3OwnedStockOperation.Attempt(ports,
                ()->!channel.cancelling && !channel.denied && chunk.equals(source.chunkPosition()) && groundCurrent(channel,source)
                    && FrontierV3OwnedStockNativeEffects.current(to.owner().owner,to.account().id(),to.binding(),to.incarnation(),destination),
                FrontierV3NativeEffect.observed(()-> {nativeMerge.run();return source.isRemoved();}),
                ()->source.isRemoved() && !destination.isRemoved() && destination.getItem().getCount()==total
                    && ItemStack.isSameItemSameComponents(destination.getItem(),destinationStack));
        service.execute(level,channel,FrontierV3OwnedStockNative.declaration(channel.request,ports),Optional.of(attempt));return false;
    }
    static boolean inventory(ServerLevel level,FrontierV3OwnedStockNative service,Container destination,ItemEntity source,BooleanSupplier nativePickup) {
        var from=service.source(source);if(from==null || !FrontierV3OwnedStockNativeEffects.matches(source.getItem(),from.binding()))return false;
        var planned=inventoryPlan(level,from,destination,source.getItem());if(planned==null)return false;
        var effect=new ResourceStockNativeEffect.GroundHandoff(from.account(),from.binding(),from.incarnation(),planned.destination());
        var channel=service.begin(from.owner(),effect);if(!service.ready(channel) || !channel.effect.equals(effect) || channel.cancelling || channel.denied)return false;
        var port=planned.remaining()==0?FrontierV3OperationEntityColumns.current(level,source.chunkPosition()).orElse(null):FrontierV3OperationEntityParticipant.nativeObject(source);
        if(port==null)return false;
        var ports=List.of(port,planned.physical().persistence().get());var before=source.getItem().copy();var chunk=source.chunkPosition();var result=new boolean[1];
        var attempt=new FrontierV3OwnedStockOperation.Attempt(ports,
                ()->!channel.cancelling && !channel.denied && chunk.equals(source.chunkPosition()) && groundCurrent(channel,source) && planned.matches(destination,planned.before()),
                FrontierV3NativeEffect.observed(()-> {
                    FrontierV3GroundItemDestruction.nativeRemoval(source,()->result[0]=nativePickup.getAsBoolean());return true;
                }),()->source.isRemoved()==(planned.remaining()==0) && source.getItem().getCount()==planned.remaining()
                    && (source.getItem().isEmpty() || ItemStack.isSameItemSameComponents(source.getItem(),before)) && planned.matches(destination,planned.after()));
        service.execute(level,channel,FrontierV3OwnedStockNative.declaration(channel.request,ports),Optional.of(attempt));return result[0];
    }
    private record InventoryPlan(ResourceStockNativeEffect.ContainerDestination destination,FrontierV3PhysicalContainer physical,
            List<ItemStack> before,List<ItemStack> after,int remaining) {
        boolean matches(Container actual,List<ItemStack> expected) {
            if(actual.getContainerSize()!=expected.size())return false;
            for(int i=0;i<expected.size();i++)if(!ItemStack.matches(actual.getItem(i),expected.get(i)))return false;return true;
        }
    }
    private static InventoryPlan inventoryPlan(ServerLevel level,FrontierV3OwnedStockNative.Source from,Container destination,ItemStack original) {
        var entity=FrontierV3ItemHandlerStorage.entity(destination);if(entity==null || destination.getContainerSize()<1 || destination.getContainerSize()>256)return null;
        var id=entity.getPersistentData().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY);if(id.isBlank())return null;
        var declared=from.owner().sources.get(new io.farfrontier.palemirror.frontier.v3.api.SubjectId(id));if(declared==null)return null;
        var p=declared.surface().position();var physical=FrontierV3FixedContainerProviders.inspect(level,new BlockPos(p.x(),p.y(),p.z()),declared.container())
                .filter(FrontierV3PhysicalContainer::declared).orElse(null);
        if(physical==null || !FrontierV3ItemHandlerStorage.same(physical.inventory(),destination))return null;
        var holder=declared.container().storage().orElseThrow().endpoint().custody();
        if(!(holder instanceof ResourceCustody.Container custody))return null;
        var read=from.owner().read().orElseThrow();
        var account=read.state().resources().accounts().get(ContainerResourceAccounts.id(custody));if(account==null)return null;
        var bindings=read.bindings().getOrDefault(account.id(),List.of());var allowed=declared.container().compartmentLayout().slots(custody.section());
        var before=new ArrayList<ItemStack>();var after=new ArrayList<ItemStack>();var transfers=new ArrayList<FungiblePhysicalHandoff.SlotAmount>();
        int remaining=from.binding().quantity();var source=from.binding();
        for(int i=0;i<destination.getContainerSize();i++) {
            var actual=destination.getItem(i);before.add(actual.copy());int amount=0;
            if(remaining>0 && destination.canPlaceItem(i,original)
                    && (!(destination instanceof WorldlyContainer sided) || sided.canPlaceItemThroughFace(i,original,null))) {
                if(actual.isEmpty())amount=remaining;
                else if(ItemStack.isSameItemSameComponents(actual,original))amount=Math.min(remaining,actual.getMaxStackSize()-actual.getCount());
            }
            if(amount>0) {
                if(!allowed.contains(i))return null;
                var address=new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(declared.container().id(),i));
                var bound=bindings.stream().filter(b->b.address().equals(address)).findFirst();
                if(bound.isPresent()?!FrontierV3OwnedStockNativeEffects.matches(actual,bound.orElseThrow()):!actual.isEmpty())return null;
                transfers.add(new FungiblePhysicalHandoff.SlotAmount(address,amount));
                after.add(original.copyWithCount(actual.getCount()+amount));remaining-=amount;
            }else after.add(actual.copy());
        }
        if(transfers.isEmpty())return null;
        return new InventoryPlan(new ResourceStockNativeEffect.ContainerDestination(account,bindings,new ResourceStockLayout.Container(from.owner().owner,custody,declared.custody()),transfers),
                physical,List.copyOf(before),List.copyOf(after),remaining);
    }
    static boolean playerEligible(ServerLevel level,ResourceStockNativeEffect.GroundExit effect) {
        var entity=level.getEntity(((ResourceCustody.Ground)effect.expected().custody()).entityId());var player=level.getServer().getPlayerList().getPlayer(effect.player().orElseThrow());
        if(!(entity instanceof ItemEntity item) || player==null || player.level()!=level || !player.isAlive() || player.isSpectator()
                || !player.getBoundingBox().inflate(1,.5,1).intersects(item.getBoundingBox()) || !FrontierV3OwnedStockNativeEffects.matches(item.getItem(),effect.binding()))return false;
        int amount=player.hasInfiniteMaterials()?item.getItem().getCount():Math.min(item.getItem().getCount(),FrontierV3GroundPlayerPickup.capacity(player.getInventory(),item.getItem()));
        return amount==effect.departed().values().stream().mapToInt(Integer::intValue).sum();
    }
    static boolean eligible(ServerLevel level,ResourceStockNativeEffect effect) {
        return switch(effect) {
            case PlayerStockContainerMove move -> FrontierV3PlayerStockMenu.eligible(level,move);
            case ResourceStockNativeEffect.ContainerDrop drop -> {
                var storage=FrontierV3PersistentHosts.exactMenuMove(level);yield storage!=null && storage.stockDropEligible(level,drop);
            }
            case ResourceStockNativeEffect.BodyDrop ignored -> true;
            case StationStockNative ignored -> true;
            case ResourceStockNativeEffect.GroundExit exit -> exit.exit()==ResourceStockNativeEffect.Exit.DESTROYED || playerEligible(level,exit);
            case ResourceStockNativeEffect.GroundHandoff handoff -> {
                var source=level.getEntity(((ResourceCustody.Ground)handoff.expected().custody()).entityId());
                if(!(source instanceof ItemEntity item) || !FrontierV3OwnedStockNativeEffects.matches(item.getItem(),handoff.binding()))yield false;
                yield switch(handoff.destination()) {
                    case ResourceStockNativeEffect.GroundDestination destination -> {
                        var target=level.getEntity(((ResourceCustody.Ground)destination.expected().custody()).entityId());
                        yield target instanceof ItemEntity other && !other.isRemoved() && item.getBoundingBox().inflate(.5,0,.5).intersects(other.getBoundingBox())
                                && FrontierV3OwnedStockNativeEffects.matches(other.getItem(),destination.binding());
                    }
                    case ResourceStockNativeEffect.ContainerDestination destination -> {
                        var owner=FrontierV3PersistentHosts.stockNative(level);var from=owner==null?null:owner.source(item);
                        if(from==null)yield false;var declared=from.owner().sources.get(destination.authority().custody().containerId());
                        if(declared==null)yield false;var p=declared.surface().position();
                        yield item.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(p.x(),p.y(),p.z(),p.x()+1,p.y()+2,p.z()+1));
                    }
                };
            }
        };
    }
    private static boolean groundCurrent(FrontierV3OwnedStockNative.Channel channel,ItemEntity source) {
        return switch (channel.effect) {
            case ResourceStockNativeEffect.GroundExit exit -> FrontierV3OwnedStockNativeEffects.current(channel.owner.owner, exit.expected().id(), exit.binding(), exit.sourceIncarnation(), source);
            case ResourceStockNativeEffect.GroundHandoff handoff -> FrontierV3OwnedStockNativeEffects.current(channel.owner.owner, handoff.expected().id(), handoff.binding(), handoff.sourceIncarnation(), source);
            default -> false;
        };
    }
    private FrontierV3OwnedGroundCallbacks(){ }
}
