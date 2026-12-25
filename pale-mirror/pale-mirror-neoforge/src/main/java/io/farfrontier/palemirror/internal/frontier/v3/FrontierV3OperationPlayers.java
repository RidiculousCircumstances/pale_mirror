package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;

/** Player.dat is a separate native save participant, never an entity-column receipt.
 * The menu cursor is not saved in Inventory: snapshots with a carried stack cannot
 * acknowledge inventory operations. No restore, guessed item match or forced UI close. */
public final class FrontierV3OperationPlayers {
    static final String KEY = "pm_v3_player_operations";
    static final String HEALTH_KEY="pm_v3_player_health_operations";
    private record Aspect(String key,FrontierV3OperationReceipt.Medium medium){}
    private static final List<Aspect> ASPECTS=List.of(new Aspect(KEY,FrontierV3OperationReceipt.Medium.PLAYER),
            new Aspect(HEALTH_KEY,FrontierV3OperationReceipt.Medium.PLAYER_HEALTH));
    private FrontierV3OperationPlayers() { }
    static FrontierV3MinecraftOperation.Participant current(ServerPlayer player) { return current(player,ASPECTS.getFirst()); }
    static FrontierV3MinecraftOperation.Participant currentHealth(ServerPlayer player) { return current(player,ASPECTS.get(1)); }
    private static FrontierV3MinecraftOperation.Participant current(ServerPlayer player,Aspect aspect) {
        var data=player.getPersistentData();
        if(!data.contains(aspect.key()))data.put(aspect.key(),new CompoundTag());
        if(!data.contains(aspect.key(),Tag.TAG_COMPOUND))throw new IllegalStateException("invalid player operation aspect");
        var bag=data.getCompound(aspect.key());
        var identity=new FrontierV3OperationReceipt.Participant(aspect.medium(),player.getStringUUID(),FrontierV3NativeObjectIdentity.lifetime(bag));
        return new FrontierV3MinecraftOperation.Participant(identity,bag,()->{});
    }
}
