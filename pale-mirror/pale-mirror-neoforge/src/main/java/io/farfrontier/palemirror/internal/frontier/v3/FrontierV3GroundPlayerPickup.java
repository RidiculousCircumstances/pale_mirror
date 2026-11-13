package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Wraps the causal Vanilla inventory add. It never discovers ownership by matching player stacks. */
public final class FrontierV3GroundPlayerPickup {
    private static final class Touch {
        final UUID entity,player;boolean inventory;
        Touch(ItemEntity entity,net.minecraft.world.entity.player.Player player){this.entity=entity.getUUID();this.player=player.getUUID();}
    }
    private static final ThreadLocal<Touch> TOUCH=new ThreadLocal<>();
    public static void touch(ItemEntity entity,net.minecraft.world.entity.player.Player player,Runnable nativeTouch) {
        var parent=TOUCH.get();var current=new Touch(entity,player);TOUCH.set(current);boolean completed=false;
        try {nativeTouch.run();completed=true;}finally {
            if(parent==null)TOUCH.remove();else TOUCH.set(parent);
            if(completed && !current.inventory && FrontierV3OwnedExactAddress.declared(entity.getItem()) && entity.level() instanceof ServerLevel level) {
                var service=FrontierV3PersistentHosts.exactPickup(level);if(service!=null)service.denied(entity,current.player);
            }
            if(completed && !current.inventory && FrontierV3OwnedGroundAddress.declared(entity) && entity.level() instanceof ServerLevel level) {
                var service=FrontierV3PersistentHosts.stockNative(level);if(service!=null)service.nativePickupDenied(entity,current.player);
            }
        }
    }
    public static boolean add(ItemEntity entity, Inventory inventory, ItemStack stack) {
        var touch=TOUCH.get();if(touch!=null && touch.entity.equals(entity.getUUID()) && touch.player.equals(inventory.player.getUUID()))touch.inventory=true;
        if (!(entity.level() instanceof ServerLevel level) || !FrontierV3PhysicalWorld.isPhysical(level)) return inventory.add(stack);
        var runtime = FrontierV3ServerLifecycle.runtimeForNativeMutation(level.getServer());
        if(FrontierV3OwnedExactAddress.declared(stack)) {
            var service=FrontierV3PersistentHosts.exactPickup(level);
            return runtime!=null && runtime.status().kind()==FrontierV3RuntimeStatus.Kind.ACTIVE && service!=null && service.pickup(level,entity,inventory,stack);
        }
        if(FrontierV3OwnedGroundAddress.declared(entity)) {
            var service=FrontierV3PersistentHosts.stockNative(level);
            return runtime!=null && runtime.status().kind()==FrontierV3RuntimeStatus.Kind.ACTIVE && service!=null
                    && FrontierV3OwnedGroundCallbacks.player(level,service,entity,inventory,stack);
        }
        if (runtime == null || runtime.status().kind() != FrontierV3RuntimeStatus.Kind.ACTIVE) return inventory.add(stack);
        return add(level, entity, inventory, stack, runtime);
    }
    static boolean add(ServerLevel level, ItemEntity entity, Inventory inventory, ItemStack stack,
            FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        var journal = FrontierV3ResourceHandoffLedger.get(level);
        // A newly spawned managed drop can still precede its canonical account.
        // Absence of that account is not permission to bypass its causal witness.
        if (journal.blocks(entity.getUUID())) return false;
        var state = runtime.decodedState().orElseThrow(); var resources = state.inventory().fungibleResources();
        var account = resources.accounts().values().stream().filter(value -> value.custody() instanceof ResourceCustody.Ground ground
                && ground.entityId().equals(entity.getUUID())).findFirst().orElse(null);
        if (account == null) return inventory.add(stack);
        if (journal.blocksAccount(account.id())) return false;
        var bindings = resources.bindings().values().stream().filter(value -> value.accountId().equals(account.id())).toList();
        if (bindings.size() != 1 || stack != entity.getItem() || stack.getComponentsPatch().size() != 0
                || stack.getCount() != bindings.getFirst().quantity()
                || !BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(bindings.getFirst().itemKind()))
            throw new IllegalStateException("ground player pickup lost its exact current native source: " + account.id());
        int before = stack.getCount(); int capacity = capacity(inventory, stack);
        int amount = inventory.player.hasInfiniteMaterials() ? before : Math.min(before, capacity);
        if (amount == 0) return inventory.add(stack);
        if (!(inventory.player instanceof net.minecraft.server.level.ServerPlayer player)) return false;
        var source = amount == before
                ? FrontierV3OperationEntityColumns.current(level, entity.chunkPosition()).orElse(null)
                : FrontierV3OperationEntityParticipant.nativeObject(entity);
        if (source == null) return false; // Native column read is pending; no witnessed mutation yet.
        var ports = List.of(source, FrontierV3OperationPlayers.current(player));
        var receipt = GroundResourcePlayerWithdrawal.prepare(state, account.id(), inventory.player.getUUID(), UUID.randomUUID(), amount);
        journal.prepareLoss(receipt); journal.persist(level); // Before either the player inventory or source stack changes.
        var declaration = new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.PLAYER_GROUND_PICKUP,
                receipt.economicOwner(), receipt.witnessId().toString(), FrontierV3OperationConfirmation.fingerprint(receipt),
                ports.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()));
        var added = new boolean[1];
        var result = FrontierV3MinecraftOperation.apply(level, declaration, ports,
                () -> !entity.isRemoved() && entity.getItem() == stack && stack.getCount() == before, FrontierV3NativeEffect.observed(() -> {
                    added[0] = inventory.add(stack);
                    if (stack.getCount() != before - amount) return false;
                    if (stack.isEmpty()) FrontierV3GroundItemDestruction.discardConsumed(entity);
                    return true;
                }), () -> stack.getCount() == before - amount && (amount != before || entity.isRemoved()));
        if (result.pending()
                || result.status() == FrontierV3MinecraftOperation.Status.NOT_APPLIED) {
            journal.retireLoss(receipt); journal.persist(level); return false;
        }
        if (result.complete()) reconcile(level, runtime, receipt);
        return added[0];
    }
    /** Recovery consumes causal operation proof, never a matching source/player count. */
    static boolean reconcile(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
            GroundResourcePlayerWithdrawal receipt) {
        return FrontierV3GroundLossOperation.reconcile(level, runtime, receipt,
                FrontierV3OperationReceipt.Protocol.PLAYER_GROUND_PICKUP);
    }
    /** Ordinary Vanilla add(-1): main slots, matching offhand, never an empty offhand or armour slot. */
    static int capacity(Inventory inventory, ItemStack source) {
        int result = 0;
        for (var destination : inventory.items) result = Math.addExact(result, capacity(inventory, source, destination, true));
        result = Math.addExact(result, capacity(inventory, source, inventory.getItem(40), false));
        return result;
    }
    private static int capacity(Inventory inventory, ItemStack source, ItemStack destination, boolean emptyAllowed) {
        if (destination.isEmpty()) return emptyAllowed ? inventory.getMaxStackSize(source) : 0;
        return destination.isStackable() && ItemStack.isSameItemSameComponents(source, destination)
                ? Math.max(0, inventory.getMaxStackSize(destination) - destination.getCount()) : 0;
    }
    private FrontierV3GroundPlayerPickup() { }
}
