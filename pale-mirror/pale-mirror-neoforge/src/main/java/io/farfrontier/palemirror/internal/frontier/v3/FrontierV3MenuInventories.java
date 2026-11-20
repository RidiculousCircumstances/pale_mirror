package io.farfrontier.palemirror.internal.frontier.v3;
import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import io.farfrontier.palemirror.internal.frontier.v3.mixin.FrontierV3CompoundContainerAccessor;
/** Common physical menu-member mapping; no equipment or quantity ownership. */
final class FrontierV3MenuInventories {
    private FrontierV3MenuInventories() { }
    static boolean affects(ServerPlayer player,AbstractContainerMenu menu,int slot,int button,ClickType kind,
            java.util.function.Predicate<net.minecraft.world.item.ItemStack> matches) {
        if(matches.test(menu.getCarried()) || slot>=0 && slot<menu.slots.size() && matches.test(menu.getSlot(slot).getItem()))return true;
        if(kind==ClickType.SWAP && (button>=0 && button<9 || button==40)
                && matches.test(player.getInventory().getItem(button)))return true;
        return (kind==ClickType.PICKUP_ALL || kind==ClickType.QUICK_CRAFT)
                && menu.slots.stream().anyMatch(value->matches.test(value.getItem()));
    }
    record Member(net.minecraft.world.Container inventory,int firstMenuSlot) {
        int localSlot(int menuSlot){int slot=menuSlot-firstMenuSlot;return slot>=0 && slot<inventory.getContainerSize()?slot:-1;}
    }
    static List<Member> members(ServerPlayer player,AbstractContainerMenu menu) {
        if(menu instanceof ChestMenu chest && chest.getContainer() instanceof BlockEntity)return List.of(new Member(chest.getContainer(),0));
        if(menu instanceof io.farfrontier.palemirror.internal.production.ProductionBenchMenu bench)return List.of(new Member(bench.inventory(),0));
        if (menu instanceof ChestMenu chest && chest.getContainer() instanceof net.minecraft.world.CompoundContainer) {
            var leaves = new java.util.ArrayList<net.minecraft.world.Container>(); flatten(chest.getContainer(), leaves);
            var members = new java.util.ArrayList<Member>(); int offset = 0;
            for (var leaf : leaves) { members.add(new Member(leaf, offset)); offset = Math.addExact(offset, leaf.getContainerSize()); }
            return List.copyOf(members);
        }
        var members = new java.util.LinkedHashMap<BlockEntity, Member>();
        var counts = new java.util.HashMap<BlockEntity, Integer>();
        for (int i = 0; i < menu.slots.size(); i++) {
            if (!(menu.getSlot(i) instanceof net.neoforged.neoforge.items.SlotItemHandler slot)) continue;
            var leaf = FrontierV3ItemHandlerStorage.leaf(slot.getItemHandler(), slot.getSlotIndex());
            var owner = FrontierV3ItemHandlerStorage.owner(leaf.handler()); if (owner == null) return List.of();
            var member = members.get(owner);
            if (member == null) { member = new Member(FrontierV3ItemHandlerStorage.inventory(owner), i); members.put(owner, member); }
            if (member.localSlot(i) != leaf.index()) throw new IllegalArgumentException("native menu slot disagrees with ordered member");
            counts.merge(owner, 1, Integer::sum);
        }
        if (members.entrySet().stream().anyMatch(entry -> counts.get(entry.getKey()) != entry.getValue().inventory().getContainerSize()))
            throw new IllegalArgumentException("native menu contains an incomplete provider");
        return List.copyOf(members.values());
    }
    private static void flatten(net.minecraft.world.Container container, List<net.minecraft.world.Container> leaves) {
        if (leaves.size() >= 54) throw new IllegalArgumentException("unbounded menu composition");
        if (container instanceof net.minecraft.world.CompoundContainer && container instanceof FrontierV3CompoundContainerAccessor access) {
            flatten(access.frontierV3$first(), leaves); flatten(access.frontierV3$second(), leaves);
        } else if (container instanceof net.minecraft.world.CompoundContainer) throw new IllegalArgumentException("compound menu has no member access");
        else leaves.add(container);
    }
}
