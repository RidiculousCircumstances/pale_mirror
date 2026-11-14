package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.internal.frontier.v3.mixin.FrontierV3CompoundContainerAccessor;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.util.*;

/** Declared menu-member mapping; the actual write remains the native clicked callback. */
final class FrontierV3ExactMenuMoveSource {
    private FrontierV3ExactMenuMoveSource() { }
    record Input(ServerPlayer player,AbstractContainerMenu menu,FrontierV3SecurityOwners.EquipmentHandle owner,
            EquipmentContainerMove.Source storage,EquipmentContainerMove.Direction direction,
            EquipmentContainerMove.PlayerSlot playerSlot,EquipmentContainerMove.ContainerSlot containerSlot,
            long playerIncarnation,long storageIncarnation,long menuIncarnation,int button,ItemStack item) { }
    static boolean touches(AbstractContainerMenu menu,int slot) {
        return FrontierV3OwnedExactAddress.declared(menu.getCarried()) || slot>=0 && slot<menu.slots.size()
                && FrontierV3OwnedExactAddress.declared(menu.getSlot(slot).getItem());
    }
    static boolean affects(ServerPlayer player,AbstractContainerMenu menu,int slot,int button,ClickType kind) {
        return affects(player,menu,slot,button,kind,FrontierV3OwnedExactAddress::declared);
    }
    static boolean affects(ServerPlayer player,AbstractContainerMenu menu,int slot,int button,ClickType kind,
            java.util.function.Predicate<ItemStack> matches) {
        if(matches.test(menu.getCarried()) || slot>=0 && slot<menu.slots.size() && matches.test(menu.getSlot(slot).getItem()))return true;
        if(kind==ClickType.SWAP && (button>=0 && button<9 || button==40)
                && matches.test(player.getInventory().getItem(button)))return true;
        return (kind==ClickType.PICKUP_ALL || kind==ClickType.QUICK_CRAFT)
                && menu.slots.stream().anyMatch(value->matches.test(value.getItem()));
    }
    static Input capture(ServerPlayer player,AbstractContainerMenu menu,int slot,int button,ClickType kind,
            FrontierV3SecurityOwners.Bindings bindings) {
        if(kind!=ClickType.QUICK_MOVE || button<0 || button>1 || player.containerMenu!=menu || !menu.getCarried().isEmpty()
                || slot<0 || slot>=menu.slots.size() || !(menu instanceof FrontierV3MenuIdentity identity))return null;
        var members=members(player,menu);
        if(members.isEmpty())return null;
        int cargoSize=members.stream().mapToInt(member->member.firstMenuSlot()+member.inventory().getContainerSize()).max().orElseThrow();
        if(cargoSize>54 || menu.slots.size()!=cargoSize+36)return null;
        var source=menu.getSlot(slot);var stack=source.getItem();
        if(!FrontierV3OwnedExactAddress.declared(stack) || stack.getCount()!=1 || !source.mayPickup(player))return null;
        var ownerId=FrontierV3OwnedExactAddress.read(stack);var owner=bindings.equipment().get(ownerId.subject());
        if(owner==null || owner.failed() || !owner.owner.equals(ownerId))return null;
        EquipmentContainerMove.Direction direction;
        if(slot<cargoSize)direction=EquipmentContainerMove.Direction.TAKE;
        else if(source.container==player.getInventory() && source.getContainerSlot()<36)direction=EquipmentContainerMove.Direction.RETURN;
        else return null;
        if(menu.slots.stream().filter(value->FrontierV3ExactItemPresentation.itemId(value.getItem()).filter(ownerId.subject()::equals).isPresent()).count()!=1)return null;
        int destination=destination(menu,stack,cargoSize,direction);if(destination<0)return null;
        int playerMenu=direction==EquipmentContainerMove.Direction.TAKE?destination:slot;
        int containerMenu=direction==EquipmentContainerMove.Direction.TAKE?slot:destination;
        var member=members.stream().filter(value->value.localSlot(containerMenu)>=0).findFirst().orElse(null);
        if(member==null)return null;
        var block=FrontierV3ItemHandlerStorage.entity(member.inventory());if(block==null)return null;
        var declared=block.getPersistentData().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY);
        if(declared.isBlank())return null;
        var storage=FrontierV3ExactContainerSources.resolve(player.serverLevel(),bindings,new SubjectId(declared));
        if(storage==null || !physical(player,storage).filter(value->FrontierV3ItemHandlerStorage.same(value.inventory(),member.inventory())).isPresent())return null;
        var nativeStorage=physical(player,storage).orElseThrow().persistence().get();
        return new Input(player,menu,owner,storage,direction,new EquipmentContainerMove.PlayerSlot(playerMenu,menu.getSlot(playerMenu).getContainerSlot()),
                new EquipmentContainerMove.ContainerSlot(containerMenu,member.localSlot(containerMenu)),
                FrontierV3OperationPlayers.current(player).identity().incarnation(),nativeStorage.identity().incarnation(),identity.frontierV3$menuIncarnation(),button,stack.copy());
    }
    private record Member(net.minecraft.world.Container inventory,int firstMenuSlot) {
        int localSlot(int menuSlot){int slot=menuSlot-firstMenuSlot;return slot>=0 && slot<inventory.getContainerSize()?slot:-1;}
    }
    private static List<Member> members(ServerPlayer player,AbstractContainerMenu menu) {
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
    private static int destination(AbstractContainerMenu menu,ItemStack stack,int size,EquipmentContainerMove.Direction direction) {
        int start=direction==EquipmentContainerMove.Direction.TAKE?menu.slots.size()-1:0;
        int end=direction==EquipmentContainerMove.Direction.TAKE?size-1:size;
        int step=direction==EquipmentContainerMove.Direction.TAKE?-1:1;
        for(int i=start;i!=end;i+=step) {
            var target=menu.getSlot(i);
            if(target.getItem().isEmpty() && target.mayPlace(stack) && target.getMaxStackSize(stack)>=1)return i;
        }
        return -1;
    }
    static Optional<FrontierV3PhysicalContainer> physical(ServerPlayer player,EquipmentContainerMove.Source storage) {
        var position=storage.surface().position();var at=new BlockPos(position.x(),position.y(),position.z());
        return FrontierV3FixedContainerProviders.inspect(player.serverLevel(),at,storage.container()).filter(FrontierV3PhysicalContainer::declared);
    }
    static boolean eligible(ServerPlayer player,EquipmentContainerMove.Prepared request,FrontierV3SecurityOwners.Bindings bindings) {
        if(!request.player().equals(player.getUUID()) || !request.storage().equals(FrontierV3ExactContainerSources.resolve(player.serverLevel(),bindings,request.storage().container().id()))
                || !player.isAlive() || player.containerMenu.containerId!=request.menuId()
                || !(player.containerMenu instanceof FrontierV3MenuIdentity menuIdentity) || menuIdentity.frontierV3$menuIncarnation()!=request.menuIncarnation()
                || !player.containerMenu.stillValid(player) || FrontierV3OperationPlayers.current(player).identity().incarnation()!=request.playerIncarnation())return false;
        var current=capture(player,player.containerMenu,request.sourceMenuSlot(),request.button(),ClickType.QUICK_MOVE,bindings);
        return current!=null && current.owner().owner.equals(request.target()) && current.storage().equals(request.storage()) && current.storageIncarnation()==request.storageIncarnation()
                && current.direction()==request.direction() && current.playerSlot().equals(request.playerSlot()) && current.containerSlot().equals(request.containerSlot())
                && FrontierV3ExactItemPresentation.exactMatch(current.item(),request.expectedItem());
    }
}
