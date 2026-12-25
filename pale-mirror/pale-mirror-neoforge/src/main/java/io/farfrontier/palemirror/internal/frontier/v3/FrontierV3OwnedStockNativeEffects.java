package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

/** Resource-family native policies. The shared operation helper does not decide
 * which endpoint may die, transfer or be replaced. */
final class FrontierV3OwnedStockNativeEffects {
    static FrontierV3OperationReceipt.Protocol protocol(ResourceStockNativeEffect effect) {
        return switch(effect) {
            case PlayerStockContainerMove ignored -> FrontierV3OperationReceipt.Protocol.PLAYER_CONTAINER_CLICK;
            case StationStockNative station -> station.use() instanceof StationStockUse.Fuel ? FrontierV3OperationReceipt.Protocol.STATION_FUEL : FrontierV3OperationReceipt.Protocol.STATION_RECIPE;
            case ResourceStockNativeEffect.ContainerDrop ignored -> FrontierV3OperationReceipt.Protocol.OWNED_CONTAINER_DROP;
            case ResourceStockNativeEffect.BodyDrop ignored -> FrontierV3OperationReceipt.Protocol.OWNED_STOCK_CORPSE_DROP;
            case ResourceStockNativeEffect.GroundExit exit -> switch(exit.exit()) {
                case PLAYER_PICKUP -> FrontierV3OperationReceipt.Protocol.PLAYER_GROUND_PICKUP;
                case DESTROYED -> FrontierV3OperationReceipt.Protocol.GROUND_DESTRUCTION;
            };
            case ResourceStockNativeEffect.GroundHandoff handoff -> switch(handoff.destination()) {
                case ResourceStockNativeEffect.GroundDestination ignored -> FrontierV3OperationReceipt.Protocol.GROUND_MERGE;
                case ResourceStockNativeEffect.ContainerDestination ignored -> FrontierV3OperationReceipt.Protocol.NATIVE_INVENTORY_TRANSFER;
            };
        };
    }
    static Optional<FrontierV3OwnedStockOperation.Attempt> autonomous(ServerLevel level,FrontierV3SecurityOwners.ResourceHandle owner,ResourceStockNativeChange.Prepared request) {
        return switch(request.effect()) {
            case PlayerStockContainerMove move -> FrontierV3PlayerStockMenu.attempt(level,owner,move);
            case StationStockNative station -> FrontierV3StationStockOperation.attempt(level, owner, station);
            case ResourceStockNativeEffect.ContainerDrop ignored -> Optional.empty();
            case ResourceStockNativeEffect.CorpseDrop drop -> corpse(level,owner,drop);
            case ResourceStockNativeEffect.AttachedCorpseDrop drop -> FrontierV3AttachedStockDeath.attempt(level, owner, drop);
            case ResourceStockNativeEffect.GroundExit exit -> exit.exit()==ResourceStockNativeEffect.Exit.DESTROYED?destruction(level,owner,exit):Optional.empty();
            case ResourceStockNativeEffect.GroundHandoff ignored -> Optional.empty();
        };
    }
    private static Optional<FrontierV3OwnedStockOperation.Attempt> corpse(ServerLevel level,FrontierV3SecurityOwners.ResourceHandle owner,ResourceStockNativeEffect.CorpseDrop request) {
        var entity=level.getEntity(ActorBodyId.entityId(owner.owner.world(),request.death().body().actorId()));
        if(!(entity instanceof Mob corpse) || corpse.isAlive())return Optional.empty();
        var slot=FrontierV3ActorResourceSlots.slot(request.binding().address());var before=FrontierV3ActorResourceSlots.get(corpse,slot).copy();
        if(!matches(before,request.binding()) || level.getEntity(request.destination().entityId())!=null)return Optional.empty();
        var source=FrontierV3OperationEntityParticipant.current(corpse,request.death().body().physicalEpoch());
        if(source.identity().incarnation()!=request.sourceIncarnation())return Optional.empty();
        var fatality=FrontierV3OperationLedger.get(level).find(request.fatalityTicket()).orElse(null);
        if(fatality==null || fatality.sequence()!=request.fatalitySequence() || !fatality.declaration().participants().equals(Set.of(source.identity()))
                || !fatality.applied().equals(fatality.declaration().participants()))return Optional.empty();
        var p=request.destination().position();var drop=new ItemEntity(level,p.x()+.5,p.y()+.25,p.z()+.5,before.copy());
        drop.setUUID(request.destination().entityId());drop.setDefaultPickUpDelay();
        drop.getPersistentData().putLong(FrontierV3NativeObjectIdentity.LIFETIME,request.carrierIncarnation());
        new FrontierV3OwnedGroundAddress(owner.owner,request.destinationAccountId(),drop.getUUID(),1,request.carrierIncarnation()).bind(drop);
        var destination=FrontierV3OperationEntityParticipant.birth(drop);var after=drop.getItem().copy();
        return Optional.of(new FrontierV3OwnedStockOperation.Attempt(List.of(source,destination),
                ()->!corpse.isAlive() && level.getEntity(corpse.getUUID())==corpse && ItemStack.matches(before,FrontierV3ActorResourceSlots.get(corpse,slot))
                    && level.getEntity(drop.getUUID())==null && fatality.applied().equals(fatality.declaration().participants()),
                FrontierV3EntityResourceDropOperation.effect(level,corpse,slot,before,drop),
                ()->FrontierV3EntityResourceDropOperation.completed(level,corpse,slot,drop,after)));
    }
    private static Optional<FrontierV3OwnedStockOperation.Attempt> destruction(ServerLevel level,FrontierV3SecurityOwners.ResourceHandle owner,ResourceStockNativeEffect.GroundExit request) {
        var ground=(ResourceCustody.Ground)request.expected().custody();var nativeEntity=level.getEntity(ground.entityId());
        if(!(nativeEntity instanceof ItemEntity entity) || !current(owner.owner,request.expected().id(),request.binding(),request.sourceIncarnation(),entity))return Optional.empty();
        // Warm asynchronously before entering Entity.setRemoved. The retirement
        // hook then finds its bag without a blocking native disk read.
        var column=FrontierV3OperationEntityColumns.current(level,entity.chunkPosition()).orElse(null);if(column==null)return Optional.empty();
        var reason=switch(request.removal().orElseThrow()){case KILLED->Entity.RemovalReason.KILLED;case DISCARDED->Entity.RemovalReason.DISCARDED;};
        var chunk=entity.chunkPosition();
        return Optional.of(new FrontierV3OwnedStockOperation.Attempt(List.of(column),
                ()->chunk.equals(entity.chunkPosition()) && current(owner.owner,request.expected().id(),request.binding(),request.sourceIncarnation(),entity),
                FrontierV3NativeEffect.observed(()-> {
                    FrontierV3GroundItemDestruction.nativeRemoval(entity,()->entity.setRemoved(reason));return entity.isRemoved();
                }),()->entity.isRemoved() && entity.getRemovalReason()==reason));
    }
    static boolean current(CanonicalOwnerId owner,io.farfrontier.palemirror.frontier.v3.api.SubjectId account,PhysicalStackBinding binding,long incarnation,ItemEntity entity) {
        if(entity.isRemoved() || !matches(entity.getItem(),binding) || !FrontierV3OwnedGroundAddress.declared(entity))return false;
        try {
            var address=FrontierV3OwnedGroundAddress.read(entity);
            return address.stock().equals(owner) && address.account().equals(account) && address.epoch()==binding.authorityEpoch() && address.incarnation()==incarnation;
        }catch(IllegalArgumentException invalid){return false;}
    }
    static boolean matches(ItemStack stack,PhysicalStackBinding binding) {
        return !stack.isEmpty() && stack.getCount()==binding.quantity()
                && ItemStack.isSameItemSameComponents(stack,new ItemStack(stack.getItem(),stack.getCount()))
                && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(binding.itemKind());
    }
    private FrontierV3OwnedStockNativeEffects(){ }
}
