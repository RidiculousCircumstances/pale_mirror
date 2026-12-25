package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.server.level.ServerPlayer;

/** Player drop input is held until the exact item's current owner admits it. */
final class FrontierV3ServerPhysicalInteractions {
    private FrontierV3ServerPhysicalInteractions() { }
    static boolean beforeExactSelectedDrop(ServerPlayer player) {
        if(!FrontierV3OwnedExactAddress.declared(player.getInventory().getSelected()) || FrontierV3OwnedExactToss.performing(player))return false;
        var toss=FrontierV3PersistentHosts.exactToss(player.serverLevel());
        if(toss!=null)toss.request(player);
        return true; // Native source remains intact while the owner persists its intention.
    }

    public static boolean holdExactItemDrop(net.minecraft.world.item.ItemStack stack) {
        return FrontierV3OwnedExactAddress.declared(stack);
    }

    public static boolean holdExactMenuDrop(ServerPlayer player,net.minecraft.world.inventory.AbstractContainerMenu menu,int slot,int button,net.minecraft.world.inventory.ClickType kind) {
        boolean cursor=slot==-999 && (kind==net.minecraft.world.inventory.ClickType.PICKUP || kind==net.minecraft.world.inventory.ClickType.QUICK_MOVE)
                && (button==0 || button==1) && holdExactItemDrop(menu.getCarried());
        boolean slotted=kind==net.minecraft.world.inventory.ClickType.THROW && menu.getCarried().isEmpty()
                && slot>=0 && slot<menu.slots.size() && holdExactItemDrop(menu.getSlot(slot).getItem());
        if(!cursor && !slotted)return false;
        var toss=FrontierV3PersistentHosts.exactToss(player.serverLevel());
        if(toss!=null)toss.request(player,menu,slot,button,kind);
        return true;
    }
}
