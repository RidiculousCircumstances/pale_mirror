package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

/** The existing resource operation owns admission/closure. Minecraft itself
 * plans merging on disposable inventories; this adapter owns no stock state. */
final class FrontierV3PlayerStockMenu {
    private static final ThreadLocal<PlayerStockContainerMove> INVOCATION = new ThreadLocal<>();
    private FrontierV3PlayerStockMenu() { }
    static boolean performing(ServerPlayer player,AbstractContainerMenu menu,int slot,int button,ClickType kind) {
        var move=INVOCATION.get();
        return move!=null && move.player().equals(player.getUUID()) && player.containerMenu==menu
                && move.menuId()==menu.containerId && menu instanceof FrontierV3MenuIdentity identity
                && identity.frontierV3$menuIncarnation()==move.menuIncarnation() && slot==move.slot() && button==move.button() && kind==ClickType.QUICK_MOVE;
    }
    static boolean hold(ServerPlayer player,AbstractContainerMenu menu,int slot,int button,ClickType kind,
            FrontierV3OwnedStockNative service,FrontierV3SecurityOwners.Bindings owners) {
        if(menu==player.inventoryMenu || player.containerMenu!=menu || performing(player,menu,slot,button,kind))return false;
        if(service.playerMenuPending(player.getUUID()))return true;
        var members=FrontierV3MenuInventories.members(player,menu);
        var declared=members.stream().filter(m->{var entity=FrontierV3ItemHandlerStorage.entity(m.inventory());
            return entity!=null && !entity.getPersistentData().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY).isBlank();}).toList();
        if(declared.isEmpty())return false;
        // Include hotbar swaps, carried stacks and bulk/drag clicks as well as
        // the clicked slot. Unsupported writes must be fenced before vanilla.
        if(!FrontierV3MenuInventories.affects(player,menu,slot,button,kind,
                stack -> !stack.isEmpty() && !FrontierV3ExactItemPresentation.marked(stack) && !stack.isDamageableItem()))return false;
        var carried=menu.getCarried();
        if(kind!=ClickType.QUICK_MOVE || button<0 || button>1 || !carried.isEmpty()
                || !(menu instanceof ChestMenu chest) || members.size()!=1 || declared.size()!=1
                || chest.getContainer().getContainerSize()!=27 || menu.slots.size()!=63)return true;
        var member=declared.getFirst();var entity=FrontierV3ItemHandlerStorage.entity(member.inventory());
        var container=new SubjectId(entity.getPersistentData().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY));
        var stocks=owners.containerStocks(container);if(stocks.size()!=1)return true;var owner=stocks.getFirst();
        var state=owner.state().orElse(null);var declaration=owner.sources.get(container);
        if(state==null || declaration==null || !state.sources().hot(container)
                || declaration.container().compartmentLayout().slots(ContainerSectionId.STOCK).size()!=27)return true;
        var physical=FrontierV3FixedContainerProviders.inspect(player.serverLevel(),entity.getBlockPos(),declaration.container()).orElse(null);
        if(physical==null || !physical.declared() || !FrontierV3ItemHandlerStorage.same(physical.inventory(),member.inventory()))return true;
        try {
            var source=new ResourceStockLayout.Container(owner.owner,new ResourceCustody.Container(container),declaration.custody());
            var account=ContainerResourceAccounts.id(source.custody());var expected=Optional.ofNullable(state.resources().accounts().get(account));
            var before=sorted(physical.inventory(),container);
            if(expected.isPresent()?!FungiblePhysicalObservation.matchesCurrentLayout(state.resources(),account,source.epoch(),before):!before.isEmpty())return true;
            var preview=preview(player,chest,slot);
            if(before.equals(preview.after()))return false;
            var effect=new PlayerStockContainerMove(source,expected,state.resources().bindingsAtAccount(account),preview.after(),player.getUUID(),UUID.randomUUID(),
                    physical.persistence().get().identity().incarnation(),FrontierV3OperationPlayers.current(player).identity().incarnation(),
                    menu.containerId,((FrontierV3MenuIdentity)menu).frontierV3$menuIncarnation(),slot,button,
                    digest(player.getInventory(),player.serverLevel()),preview.playerAfter());
            effect.apply(owner.owner,state.resources()); // Refuse an unsupported/claimed edit before Minecraft changes.
            service.begin(owner,effect);
        } catch(IllegalArgumentException invalid) {
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.debug("PMV3_PLAYER_QUANTITY_MOVE_WAIT container={} reason={}",container,invalid.getMessage());
        }
        return true;
    }
    private record Preview(List<FungiblePhysicalObservation.Stack> after,String playerAfter) { }
    private static Preview preview(ServerPlayer player,ChestMenu menu,int slot) {
        var inventory=new Inventory(player);for(int i=0;i<inventory.getContainerSize();i++)inventory.setItem(i,player.getInventory().getItem(i).copy());
        var container=new SimpleContainer(menu.getContainer().getContainerSize());
        for(int i=0;i<container.getContainerSize();i++)container.setItem(i,menu.getContainer().getItem(i).copy());
        // ChestMenu.quickMoveStack performs the same vanilla merge and partial
        // transfer on copies. It neither drops items nor calls a world container.
        ChestMenu.threeRows(menu.containerId,inventory,container).quickMoveStack(player,slot);
        var id=new SubjectId(FrontierV3ItemHandlerStorage.entity(menu.getContainer()).getPersistentData().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY));
        return new Preview(sorted(container,id),digest(inventory,player.serverLevel()));
    }
    private static List<FungiblePhysicalObservation.Stack> sorted(Container inventory,SubjectId container) {
        return FrontierV3StockSourceProjection.plainImage(inventory,container).entrySet().stream().sorted(Map.Entry.comparingByKey()).map(Map.Entry::getValue).toList();
    }
    private static String digest(Inventory inventory,ServerLevel level) {
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            for(int slot=0;slot<inventory.getContainerSize();slot++) {
                digest.update((slot+":"+inventory.getItem(slot).saveOptional(level.registryAccess())+"\n").getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch(java.security.NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    static boolean eligible(ServerLevel level,PlayerStockContainerMove effect) {
        var player=level.getServer().getPlayerList().getPlayer(effect.player());
        return player!=null && player.serverLevel()==level && player.isAlive() && player.containerMenu instanceof ChestMenu
                && player.containerMenu.containerId==effect.menuId() && player.containerMenu instanceof FrontierV3MenuIdentity identity
                && identity.frontierV3$menuIncarnation()==effect.menuIncarnation() && player.containerMenu.getCarried().isEmpty()
                && player.containerMenu.stillValid(player) && FrontierV3OperationPlayers.current(player).identity().incarnation()==effect.playerIncarnation();
    }
    private static boolean previewMatches(ServerPlayer player,ChestMenu menu,PlayerStockContainerMove effect) {
        var planned=preview(player,menu,effect.slot());
        return planned.after().equals(effect.after()) && planned.playerAfter().equals(effect.playerAfter());
    }
    static Optional<FrontierV3OwnedStockOperation.Attempt> attempt(ServerLevel level,FrontierV3SecurityOwners.ResourceHandle owner,PlayerStockContainerMove effect) {
        if(!eligible(level,effect))return Optional.empty();
        var player=level.getServer().getPlayerList().getPlayer(effect.player());var menu=(ChestMenu)player.containerMenu;
        var declaration=owner.sources.get(effect.source().custody().containerId());if(declaration==null)return Optional.empty();
        var at=declaration.surface().position();var physical=FrontierV3FixedContainerProviders.inspect(level,new net.minecraft.core.BlockPos(at.x(),at.y(),at.z()),declaration.container()).orElse(null);
        if(physical==null || !physical.declared())return Optional.empty();
        var ports=List.of(physical.persistence().get(),FrontierV3OperationPlayers.current(player));
        if(ports.getFirst().identity().incarnation()!=effect.sourceIncarnation())return Optional.empty();
        java.util.function.BooleanSupplier before=()->eligible(level,effect) && digest(player.getInventory(),level).equals(effect.playerBefore())
                && previewMatches(player,menu,effect);
        java.util.function.BooleanSupplier after=()->sorted(physical.inventory(),effect.source().custody().containerId()).equals(effect.after())
                && digest(player.getInventory(),level).equals(effect.playerAfter()) && menu.getCarried().isEmpty();
        return Optional.of(new FrontierV3OwnedStockOperation.Attempt(ports,before,FrontierV3NativeEffect.observed(()->{
            if(INVOCATION.get()!=null)throw new IllegalStateException("nested quantity menu callback");
            INVOCATION.set(effect);try{menu.clicked(effect.slot(),effect.button(),ClickType.QUICK_MOVE,player);}finally{INVOCATION.remove();}
            menu.broadcastFullState();return after.getAsBoolean();
        }),after));
    }
}
