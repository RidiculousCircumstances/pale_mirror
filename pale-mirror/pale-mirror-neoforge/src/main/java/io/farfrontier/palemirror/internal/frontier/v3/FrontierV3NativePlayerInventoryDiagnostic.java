package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.JsonObject;
import io.farfrontier.palemirror.frontier.v3.api.FrontierScheduleView;
import net.minecraft.server.MinecraftServer;

/** Explicit named native-player inspection, separate from the map's position view. */
final class FrontierV3NativePlayerInventoryDiagnostic {
    static String render(MinecraftServer server,FrontierScheduleView checkpoint,String name) {
        var player=server.getPlayerList().getPlayerByName(name);
        if(player==null)return FrontierV3DiagnosticJson.unavailable("player_inventory",name,checkpoint,"player_offline");
        var json=new JsonObject();json.addProperty("schema",1);json.addProperty("kind","player_inventory");json.addProperty("id",name);json.addProperty("instant",checkpoint.instant().ticks());
        json.addProperty("status","ok");json.addProperty("name",player.getGameProfile().getName());json.addProperty("player",player.getUUID().toString());
        var totals=new java.util.TreeMap<String,Integer>();
        for(int slot=0;slot<player.getInventory().getContainerSize();slot++) {
            var stack=player.getInventory().getItem(slot);
            if(!stack.isEmpty())totals.merge(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),stack.getCount(),Math::addExact);
        }
        var counts=new JsonObject();totals.forEach(counts::addProperty);json.add("itemCounts",counts);
        json.addProperty("totalCount",totals.values().stream().mapToInt(Integer::intValue).sum());
        var carried=player.containerMenu.getCarried();var cursor=new JsonObject();cursor.addProperty("count",carried.getCount());
        if(!carried.isEmpty())cursor.addProperty("item",net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(carried.getItem()).toString());
        json.add("carried",cursor);
        if(player.containerMenu!=player.inventoryMenu) {
            var stored=new java.util.TreeMap<String,Integer>();
            for(var slot:player.containerMenu.slots)if(slot.container!=player.getInventory() && !slot.getItem().isEmpty())
                stored.merge(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(slot.getItem().getItem()).toString(),slot.getItem().getCount(),Math::addExact);
            var countsInMenu=new JsonObject();stored.forEach(countsInMenu::addProperty);json.add("openContainerItemCounts",countsInMenu);
        }
        return FrontierV3DiagnosticJson.bounded("player_inventory",name,checkpoint,json.toString());
    }
    private FrontierV3NativePlayerInventoryDiagnostic(){ }
}
