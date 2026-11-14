package io.farfrontier.palemirror.internal.frontier.v3;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import java.util.*;

/** Process-local fault injection at the native-effect/domain-result boundary; no canonical mutation. */
final class FrontierV3OwnedResultControl {
    private static final Set<MinecraftServer> HELD = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<MinecraftServer> COMBAT_HELD = Collections.newSetFromMap(new IdentityHashMap<>());
    private FrontierV3OwnedResultControl() { }
    static LiteralArgumentBuilder<CommandSourceStack> branch() { return branch("menu_result_delivery",HELD); }
    static LiteralArgumentBuilder<CommandSourceStack> combatBranch() { return branch("combat_result_delivery",COMBAT_HELD); }
    private static LiteralArgumentBuilder<CommandSourceStack> branch(String command,Set<MinecraftServer> heldServers) {
        return Commands.literal(command)
                .requires(source -> source.hasPermission(4) && !System.getProperty("pale_mirror.frontier_v3.pilot.run_id","").isBlank())
                .then(Commands.argument("held",BoolArgumentType.bool()).executes(context -> {
                    var server=context.getSource().getServer();
                    boolean held=BoolArgumentType.getBool(context,"held");
                    if(held)heldServers.add(server);else heldServers.remove(server);
                    context.getSource().sendSuccess(()->Component.literal("PMV3_RESULT_DELIVERY kind="+command+" held="+held),false);
                    return 1;
                }));
    }
    static boolean held(MinecraftServer server) { return HELD.contains(server); }
    static boolean combatHeld(MinecraftServer server) { return COMBAT_HELD.contains(server); }
    static void forget(MinecraftServer server) { HELD.remove(server);COMBAT_HELD.remove(server); }
}
