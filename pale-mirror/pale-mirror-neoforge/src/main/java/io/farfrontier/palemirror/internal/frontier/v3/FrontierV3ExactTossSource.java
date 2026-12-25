package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentPlayerToss;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;

/** Native access to the explicitly retained source; never searches for a replacement item. */
final class FrontierV3ExactTossSource {
    private FrontierV3ExactTossSource() { }
    static EquipmentPlayerToss.Source capture(ServerPlayer player,AbstractContainerMenu menu,int slot,int button,ClickType kind) {
        if(menu!=player.containerMenu || (button!=0 && button!=1))return null;
        var pressed=button==0?EquipmentPlayerToss.Button.PRIMARY:EquipmentPlayerToss.Button.SECONDARY;
        var incarnation=FrontierV3MenuIdentity.current(menu);
        if(slot==-999 && (kind==ClickType.PICKUP || kind==ClickType.QUICK_MOVE))
            return new EquipmentPlayerToss.MenuCursor(menu.containerId,incarnation,
                    kind==ClickType.PICKUP?EquipmentPlayerToss.CursorAction.PICKUP:EquipmentPlayerToss.CursorAction.QUICK_MOVE,pressed);
        if(kind==ClickType.THROW && menu.getCarried().isEmpty() && slot>=0 && slot<menu.slots.size()) {
            var nativeSlot=menu.getSlot(slot);
            if(nativeSlot.container==player.getInventory())return new EquipmentPlayerToss.MenuSlot(
                    menu.containerId,incarnation,slot,nativeSlot.getSlotIndex(),pressed);
        }
        return null; // Container custody is a different source owner, not a player-inventory slot.
    }
    static boolean current(ServerPlayer player,EquipmentPlayerToss.Source source) {
        return switch(source) {
            case EquipmentPlayerToss.SelectedSlot selected -> player.getInventory().selected==selected.slot();
            case EquipmentPlayerToss.MenuSlot slot -> sameMenu(player,slot.menuId(),slot.menuIncarnation())
                    && slot.slot()<player.containerMenu.slots.size()
                    && player.containerMenu.getSlot(slot.slot()).container==player.getInventory()
                    && player.containerMenu.getSlot(slot.slot()).getSlotIndex()==slot.inventorySlot()
                    && player.containerMenu.getCarried().isEmpty();
            case EquipmentPlayerToss.MenuCursor cursor -> sameMenu(player,cursor.menuId(),cursor.menuIncarnation());
        };
    }
    private static boolean sameMenu(ServerPlayer player,int id,long incarnation) {
        return player.containerMenu.containerId==id && FrontierV3MenuIdentity.current(player.containerMenu)==incarnation;
    }
    static ItemStack stack(ServerPlayer player,EquipmentPlayerToss.Source source) {
        if(!current(player,source))return ItemStack.EMPTY;
        return switch(source) {
            case EquipmentPlayerToss.SelectedSlot selected -> player.getInventory().getItem(selected.slot());
            case EquipmentPlayerToss.MenuSlot slot -> player.containerMenu.getSlot(slot.slot()).getItem();
            case EquipmentPlayerToss.MenuCursor ignored -> player.containerMenu.getCarried();
        };
    }
    static boolean present(ServerPlayer player,EquipmentPlayerToss.Source source) {
        if(!current(player,source))return false;
        return switch(source) {
            case EquipmentPlayerToss.SelectedSlot ignored -> true;
            case EquipmentPlayerToss.MenuSlot slot -> player.containerMenu.stillValid(player)
                    && player.containerMenu.getSlot(slot.slot()).isActive() && player.containerMenu.getSlot(slot.slot()).mayPickup(player);
            case EquipmentPlayerToss.MenuCursor ignored -> player.containerMenu.stillValid(player);
        };
    }
    static boolean cleared(ServerPlayer player,EquipmentPlayerToss.Source source) {
        return current(player,source) && stack(player,source).isEmpty();
    }
    static boolean matchesClick(EquipmentPlayerToss.Source source,AbstractContainerMenu menu,int slot,int button,ClickType kind) {
        return switch(source) {
            case EquipmentPlayerToss.SelectedSlot ignored -> false;
            case EquipmentPlayerToss.MenuSlot selected -> menu.containerId==selected.menuId()
                    && FrontierV3MenuIdentity.current(menu)==selected.menuIncarnation() && slot==selected.slot()
                    && button==button(selected.button()) && kind==ClickType.THROW;
            case EquipmentPlayerToss.MenuCursor cursor -> menu.containerId==cursor.menuId()
                    && FrontierV3MenuIdentity.current(menu)==cursor.menuIncarnation() && slot==-999
                    && button==button(cursor.button()) && kind==action(cursor.action());
        };
    }
    /** Primary cursor drop calls Player.drop BEFORE clearing the cursor; the other paths remove first. */
    static boolean atTossEvent(ServerPlayer player,EquipmentPlayerToss.Prepared request) {
        if(request.source() instanceof EquipmentPlayerToss.MenuCursor cursor && cursor.button()==EquipmentPlayerToss.Button.PRIMARY)
            return current(player,cursor) && FrontierV3ExactItemPresentation.exactMatch(stack(player,cursor),request.expectedItem());
        return cleared(player,request.source());
    }
    static boolean perform(ServerPlayer player,EquipmentPlayerToss.Source source) {
        return switch(source) {
            case EquipmentPlayerToss.SelectedSlot ignored -> player.drop(true);
            case EquipmentPlayerToss.MenuSlot slot -> click(player,slot.slot(),button(slot.button()),ClickType.THROW);
            case EquipmentPlayerToss.MenuCursor cursor -> click(player,-999,button(cursor.button()),action(cursor.action()));
        };
    }
    private static boolean click(ServerPlayer player,int slot,int button,ClickType kind) {
        player.containerMenu.clicked(slot,button,kind,player);player.containerMenu.broadcastChanges();return true;
    }
    private static int button(EquipmentPlayerToss.Button button) {
        return switch(button){case PRIMARY -> 0;case SECONDARY -> 1;};
    }
    private static ClickType action(EquipmentPlayerToss.CursorAction action) {
        return switch(action){case PICKUP -> ClickType.PICKUP;case QUICK_MOVE -> ClickType.QUICK_MOVE;};
    }
}
