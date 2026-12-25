package io.farfrontier.palemirror;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class PaleMirrorItems {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(PaleMirrorMod.MOD_ID);
    public static final DeferredItem<net.minecraft.world.item.Item> COTTON = ITEMS.registerSimpleItem("cotton");
    public static final DeferredItem<net.minecraft.world.item.Item> IRON_ARROWHEAD = ITEMS.registerSimpleItem("iron_arrowhead");
    public static final DeferredItem<net.minecraft.world.item.Item> BANDAGE = ITEMS.registerSimpleItem("bandage");
    public static final DeferredItem<net.minecraft.world.item.Item> CLOTH = ITEMS.registerSimpleItem("cloth");
    private PaleMirrorItems() { }
    public static void register(IEventBus bus) { ITEMS.register(bus); }
}
