package io.farfrontier.palemirror;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3DiagnosticView;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Commands of the supported Frontier V3 runtime. */
final class PaleMirrorCommandRegistrar {
    private PaleMirrorCommandRegistrar() { }
    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(commandTree());
    }
    static LiteralArgumentBuilder<CommandSourceStack> commandTree() {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("pale_mirror")
                .then(Commands.literal("status").requires(source -> source.hasPermission(2)).executes(context -> {
                    String status = FrontierV3ServerLifecycle.status(context.getSource().getServer());
                    context.getSource().sendSuccess(() -> Component.literal(status), false);
                    return 1;
                }));
        LiteralArgumentBuilder<CommandSourceStack> v3 = Commands.literal("v3")
                .requires(source -> source.hasPermission(2) && FrontierV3ServerLifecycle.ownsPhysicalWorld(source.getServer()));
        LiteralArgumentBuilder<CommandSourceStack> inspect = Commands.literal("inspect");
        for (FrontierV3DiagnosticView view : FrontierV3DiagnosticView.values()) {
            if (view.token().equals("status")) inspect.then(Commands.literal(view.token())
                    .executes(context -> v3Diagnostic(context, view.token(), ""))
                    .then(Commands.argument("id", StringArgumentType.greedyString())
                            .executes(context -> v3Diagnostic(context, view.token(), StringArgumentType.getString(context, "id")))));
            else if (view.requiresId()) inspect.then(diagnosticObject(view.token()));
            else inspect.then(Commands.literal(view.token()).executes(context -> v3Diagnostic(context, view.token(), "")));
        }
        v3.then(inspect);
        io.farfrontier.palemirror.internal.frontier.v3.FrontierV3DeveloperCommands.branches().forEach(v3::then);
        root.then(v3);
        // Generator-only preparation is useful before a resident world exists.
        // This is the same bounded search owner, independent of simulation admission.
        root.then(io.farfrontier.palemirror.internal.frontier.v3.FrontierV3TerrainSearchCommands.branch());
        return root;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> diagnosticObject(String view) {
        return Commands.literal(view).then(Commands.argument("id", StringArgumentType.greedyString())
                .executes(context -> v3Diagnostic(context, view, StringArgumentType.getString(context, "id"))));
    }

    private static int v3Diagnostic(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context, String view, String id) {
        // A command response is one observation even when a sink evaluates its
        // message supplier repeatedly (queue age and JVM counters keep moving).
        String response = FrontierV3ServerLifecycle.diagnostic(context.getSource().getServer(), view, id);
        context.getSource().sendSuccess(() -> Component.literal(response), false);
        return 1;
    }
}
