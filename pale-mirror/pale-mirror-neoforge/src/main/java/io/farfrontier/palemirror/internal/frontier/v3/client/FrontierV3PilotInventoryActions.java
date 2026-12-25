package io.farfrontier.palemirror.internal.frontier.v3.client;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;

/** Exact ordinary menu protocol used by the development-only visible pilot. */
final class FrontierV3PilotInventoryActions {
    private FrontierV3PilotInventoryActions() { }

    record QuickMoveAttempt(int menuId,int stateId,int sourceSlot,net.minecraft.world.item.ItemStack source,int beforeQuantity,boolean serverAcknowledgement){}
    record QuickMoveResult(boolean complete,QuickMoveAttempt attempt,String detail){}
    /** A new click is permitted only after a server state update restored the exact unchanged preimage. */
    static QuickMoveResult quickMove(Minecraft minecraft,ResourceLocation item,int count,boolean intoContainer,QuickMoveAttempt previous){
        var menu=minecraft.player.containerMenu;
        int quantity=intoContainer?containerQuantity(minecraft,item):playerQuantity(minecraft,item);
        if(previous!=null){
            if(previous.menuId()!=menu.containerId)throw new IllegalStateException("quick move lost its exact open menu");
            var actual=menu.getSlot(previous.sourceSlot()).getItem();
            // The independent executor sends a full server menu after applying its retained native move.
            // A locally predicted destination cannot close the menu while that asynchronous operation is still preparing.
            if(quantity==previous.beforeQuantity()+count && actual.isEmpty() && (!previous.serverAcknowledgement() || menu.getStateId()!=previous.stateId()))
                return new QuickMoveResult(true,null,"destination reached");
            if(menu.getStateId()==previous.stateId())return new QuickMoveResult(false,previous,"await server menu acknowledgement");
            if(quantity!=previous.beforeQuantity() || actual.getCount()!=previous.source().getCount()
                    || !net.minecraft.world.item.ItemStack.isSameItemSameComponents(actual,previous.source()))
                return new QuickMoveResult(false,previous,"changed postimage is not permission to retry");
        }
        var source=menu.slots.stream().filter(slot->(slot.container==minecraft.player.getInventory())==intoContainer).filter(slot->sameStack(slot,item,count)).findFirst().orElse(null);
        if(source==null)return new QuickMoveResult(false,null,"declared source stack is unavailable");
        int index=menu.slots.indexOf(source);
        var next=new QuickMoveAttempt(menu.containerId,menu.getStateId(),index,source.getItem().copy(),quantity,
                io.farfrontier.palemirror.internal.frontier.v3.FrontierV3OwnedExactAddress.declared(source.getItem()));
        minecraft.gameMode.handleInventoryMouseClick(menu.containerId,index,0,ClickType.QUICK_MOVE,minecraft.player);
        return new QuickMoveResult(false,next,"click submitted");
    }

    /** Sends ordinary player/menu packets once; later server diagnostics decide the outcome. */
    static void attemptPlayerDrop(Minecraft minecraft,JsonObject action) {
        var player=minecraft.player;var menu=player.containerMenu;
        if(menu!=player.inventoryMenu || !menu.getCarried().isEmpty())throw new IllegalStateException("drop probe needs the empty-cursor player menu");
        var item=ResourceLocation.parse(action.get("item").getAsString());int count=action.get("count").getAsInt();
        var candidates=menu.slots.stream().filter(slot->slot.container==player.getInventory()
                && slot.getContainerSlot()<36 && sameStack(slot,item,count)).toList();
        if(candidates.size()!=1)throw new IllegalStateException("drop probe needs one exact source stack");
        var source=candidates.getFirst();int slot=menu.slots.indexOf(source);
        switch(action.get("mode").getAsString()) {
            case "hotbar" -> {
                int selected=source.getContainerSlot();if(selected<0 || selected>=9)throw new IllegalStateException("drop source is outside the actual hotbar");
                player.getInventory().selected=selected;
                player.connection.send(new net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket(selected));
                player.drop(true);
            }
            case "slot" -> minecraft.gameMode.handleInventoryMouseClick(menu.containerId,slot,1,ClickType.THROW,player);
            case "cursor" -> {
                minecraft.gameMode.handleInventoryMouseClick(menu.containerId,slot,0,ClickType.PICKUP,player);
                minecraft.gameMode.handleInventoryMouseClick(menu.containerId,-999,0,ClickType.PICKUP,player);
            }
            default -> throw new IllegalArgumentException("unknown native player drop source");
        }
    }

    /** Ordinary operator commands target the previously observed exact native UUID, never a canonical result. */
    static void destroyEquipmentCarrier(Minecraft minecraft,JsonObject action,JsonObject actor) {
        if(!actor.has("equipmentCustody") || !actor.get("equipmentCustody").getAsString().equals("WORLD_CARRIER")
                || !actor.has("nativeEquipmentCarrier") || !actor.get("nativeEquipmentCarrier").getAsBoolean()
                || actor.get("equipmentRetired").getAsBoolean() || actor.get("equipmentLossPending").getAsBoolean())
            throw new IllegalStateException("exact destruction source is not the observed live ground item");
        var id=java.util.UUID.fromString(actor.get("equipmentCarrierUuid").getAsString());
        var source=minecraft.level.entitiesForRendering().iterator();boolean present=false;
        while(source.hasNext()) {
            var entity=source.next();
            if(entity.getUUID().equals(id) && entity instanceof net.minecraft.world.entity.item.ItemEntity && !entity.isRemoved())present=true;
        }
        if(!present)throw new IllegalStateException("exact destruction source was not received by this native client");
        // A bounded native velocity is an arranged physical condition; movement and persistence remain ordinary.
        if(action.has("crossChunk") && action.get("crossChunk").getAsBoolean()) {
            var position=actor.getAsJsonObject("equipmentCustodyPosition");
            if(position==null)throw new IllegalStateException("moving loss source lacks its observed native position");
            double x=position.get("x").getAsDouble(),y=position.get("y").getAsDouble()+64,z=position.get("z").getAsDouble();
            // Arrange free air so the building cannot stop the requested motion; keep ordinary player demand nearby.
            minecraft.player.connection.sendCommand("tp "+id+" "+x+" "+y+" "+z);
            minecraft.player.connection.sendCommand("tp @s "+(x+64)+" "+y+" "+z);
            minecraft.player.connection.sendCommand("data merge entity "+id+" {Motion:[8.0d,0.0d,0.0d]}");
        }
        minecraft.player.connection.sendCommand("kill "+id);
    }

    static void clickMenuButton(Minecraft minecraft, JsonObject action) {
        if (minecraft.player.containerMenu == minecraft.player.inventoryMenu)
            throw new IllegalStateException("ordinary menu button requires an open container");
        minecraft.gameMode.handleInventoryButtonClick(minecraft.player.containerMenu.containerId, action.get("button").getAsInt());
    }

    static Result openContainer(Minecraft minecraft, net.minecraft.core.BlockPos target, boolean attempted) {
        if (minecraft.player.containerMenu != minecraft.player.inventoryMenu) return Result.finished();
        if (attempted) return Result.waiting();
        minecraft.gameMode.useItemOn(minecraft.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(target),
                        net.minecraft.core.Direction.UP, target, false));
        return Result.afterClick();
    }

    static Result splitMoveFromContainer(Minecraft minecraft, JsonObject action, boolean attempted) {
        if (minecraft.player.containerMenu == minecraft.player.inventoryMenu) return Result.waiting();
        ResourceLocation item = ResourceLocation.parse(action.get("item").getAsString());
        int sourceCount = action.get("sourceCount").getAsInt(); int movedCount = action.get("movedCount").getAsInt();
        int remaining = sourceCount - movedCount;
        if (attempted) {
            boolean sourceRetained = minecraft.player.containerMenu.slots.stream().filter(slot -> slot.container != minecraft.player.getInventory())
                    .anyMatch(slot -> sameStack(slot, item, remaining));
            boolean playerReceived = minecraft.player.containerMenu.slots.stream().filter(slot -> slot.container == minecraft.player.getInventory())
                    .anyMatch(slot -> sameStack(slot, item, movedCount));
            return sourceRetained && playerReceived ? Result.finished() : Result.waiting();
        }
        Slot source = minecraft.player.containerMenu.slots.stream().filter(slot -> slot.container != minecraft.player.getInventory())
                .filter(slot -> sameStack(slot, item, sourceCount)).findFirst().orElse(null);
        Slot destination = minecraft.player.containerMenu.slots.stream().filter(slot -> slot.container == minecraft.player.getInventory())
                .filter(slot -> slot.getItem().isEmpty()).findFirst().orElse(null);
        if (source == null || destination == null) return Result.waiting();
        int sourceSlot = minecraft.player.containerMenu.slots.indexOf(source);
        int destinationSlot = minecraft.player.containerMenu.slots.indexOf(destination);
        if (sourceSlot < 0 || destinationSlot < 0) throw new IllegalStateException("split move slot is absent from the open container menu");
        minecraft.gameMode.handleInventoryMouseClick(minecraft.player.containerMenu.containerId, sourceSlot, 1, ClickType.PICKUP, minecraft.player);
        minecraft.gameMode.handleInventoryMouseClick(minecraft.player.containerMenu.containerId, destinationSlot, 0, ClickType.PICKUP, minecraft.player);
        return Result.afterClick();
    }

    /** Two ordinary left-clicks move an unchanged owned stack to a declared empty chest slot. */
    static Result moveWithinContainer(Minecraft minecraft, JsonObject action, boolean attempted) {
        if (minecraft.player.containerMenu == minecraft.player.inventoryMenu) return Result.waiting();
        ResourceLocation item = ResourceLocation.parse(action.get("item").getAsString());
        int count = action.get("count").getAsInt();
        int destinationIndex = action.get("destinationSlot").getAsInt();
        Slot destination = minecraft.player.containerMenu.slots.stream()
                .filter(slot -> slot.container != minecraft.player.getInventory() && slot.getSlotIndex() == destinationIndex)
                .findFirst().orElseThrow(() -> new IllegalStateException("declared chest destination slot is absent"));
        if (attempted) return sameStack(destination, item, count) && minecraft.player.containerMenu.getCarried().isEmpty()
                ? Result.finished() : Result.waiting();
        if (!destination.getItem().isEmpty() || !minecraft.player.containerMenu.getCarried().isEmpty())
            throw new IllegalStateException("ordinary chest reorder needs an empty destination and cursor");
        Slot source = minecraft.player.containerMenu.slots.stream()
                .filter(slot -> slot.container != minecraft.player.getInventory() && slot.getSlotIndex() != destinationIndex)
                .filter(slot -> sameStack(slot, item, count)).findFirst().orElse(null);
        if (source == null) return Result.waiting();
        int sourceSlot = minecraft.player.containerMenu.slots.indexOf(source);
        int destinationSlot = minecraft.player.containerMenu.slots.indexOf(destination);
        minecraft.gameMode.handleInventoryMouseClick(minecraft.player.containerMenu.containerId, sourceSlot, 0, ClickType.PICKUP, minecraft.player);
        minecraft.gameMode.handleInventoryMouseClick(minecraft.player.containerMenu.containerId, destinationSlot, 0, ClickType.PICKUP, minecraft.player);
        return Result.afterClick();
    }

    static int playerQuantity(Minecraft minecraft, ResourceLocation item) {
        return quantity(minecraft, item, true);
    }
    static int containerQuantity(Minecraft minecraft, ResourceLocation item) {
        return quantity(minecraft, item, false);
    }
    private static int quantity(Minecraft minecraft, ResourceLocation item, boolean inPlayer) {
        return minecraft.player.containerMenu.slots.stream()
                .filter(slot -> (slot.container == minecraft.player.getInventory()) == inPlayer)
                .filter(slot -> !slot.getItem().isEmpty() && BuiltInRegistries.ITEM.getKey(slot.getItem().getItem()).equals(item))
                .mapToInt(slot -> slot.getItem().getCount()).sum();
    }

    static boolean sameStack(Slot slot, ResourceLocation item, int count) {
        return !slot.getItem().isEmpty() && slot.getItem().getCount() == count && BuiltInRegistries.ITEM.getKey(slot.getItem().getItem()).equals(item);
    }

    record Result(boolean attempted, boolean complete) {
        static Result waiting() { return new Result(false, false); }
        static Result afterClick() { return new Result(true, false); }
        static Result finished() { return new Result(true, true); }
    }
}
