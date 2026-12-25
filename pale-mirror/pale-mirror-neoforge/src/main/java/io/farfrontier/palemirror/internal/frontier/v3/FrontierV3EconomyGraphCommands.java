package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.GsonBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Operator-requested export. One outstanding task per server; no live object is read by its writer. */
@EventBusSubscriber(modid = PaleMirrorMod.MOD_ID)
public final class FrontierV3EconomyGraphCommands {
    private static final Map<MinecraftServer, Export> EXPORTS = new IdentityHashMap<>();
    private static final class Export {
        volatile String status = "BUILDING";
        final CompletableFuture<Void> done = new CompletableFuture<>();
    }
    private FrontierV3EconomyGraphCommands() { }
    public static LiteralArgumentBuilder<CommandSourceStack> branch() {
        return Commands.literal("economy").requires(source -> source.hasPermission(4))
                .then(Commands.literal("graph").then(Commands.argument("settlement", ResourceLocationArgument.id())
                    .executes(context -> export(context.getSource(), new SubjectId(ResourceLocationArgument.getId(context, "settlement").toString())))))
                .then(Commands.literal("status").executes(context -> reply(context.getSource(), status(context.getSource().getServer()))));
    }
    private static int export(CommandSourceStack source, SubjectId home) {
        var server = source.getServer(); var old = EXPORTS.get(server);
        if (old != null && !old.done.isDone()) return reply(source, "Economy graph " + old.status + "; use economy status");
        var host = FrontierV3PersistentHosts.get(server);
        if (host == null || host.phase() != FrontierV3PersistentHost.Phase.REGISTERED) return reply(source, "Persistent owners not ready");
        FrontierV3EconomyGraphSnapshot captured;
        try { captured = FrontierV3EconomyGraphSnapshot.capture(host, home, FrontierV3PhysicalWorld.require(server).getGameTime()); }
        catch (IllegalArgumentException | IllegalStateException unavailable) { return reply(source, unavailable.getMessage()); }
        var directory = server.getServerDirectory().resolve("debug/pale-mirror/economy");
        var task = new Export(); EXPORTS.put(server, task);
        Thread.ofVirtual().name("pm-economy-graph-export").start(() -> {
            try {
                var graph = FrontierV3EconomyGraph.build(captured);
                var file = write(directory, graph);
                task.status = "SAVED " + file + " nodes=" + graph.nodes().size() + " edges=" + graph.edges().size();
                task.done.complete(null);
            } catch (Exception failure) {
                task.status = "FAILED " + failure; task.done.completeExceptionally(failure);
                PaleMirrorMod.LOGGER.error("PMV3_ECONOMY_GRAPH_FAILED", failure);
            }
        });
        return reply(source, "Economy graph BUILDING; use economy status");
    }
    static Path write(Path directory, FrontierV3EconomyGraph.Graph graph) throws IOException {
        Files.createDirectories(directory);
        var file = directory.resolve("economy-" + UUID.randomUUID() + ".json");
        try {
            Files.writeString(Path.of(file + ".mmd"), FrontierV3EconomyGraph.mermaid(graph));
            var text = new StringBuilder("Economy graph " + graph.metadata() + "\n\n");
            text.append("Conditions are snapshot observations; jobs/phases do not prove progress. Use activity_trace for execution history.\n\n");
            for (var node : graph.nodes()) if (!node.kind().equals("ITEM")) text.append(node.id()).append(" ").append(node.connection()).append(" ").append(node.observation())
                    .append(" reasons=").append(node.reasons()).append(" facts=").append(node.facts()).append('\n');
            Files.writeString(Path.of(file + ".txt"), text);
            // Publish the JSON completion marker after its companion files.
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(graph) + "\n");
            rotate(directory);
            return file;
        } catch (IOException | RuntimeException failure) {
            for (var suffix : List.of("", ".mmd", ".txt")) {
                try { Files.deleteIfExists(Path.of(file + suffix)); }
                catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            }
            throw failure;
        }
    }
    private static void rotate(Path directory) throws IOException {
        List<Path> files;
        try (var stream = Files.list(directory)) {
            files = stream.filter(path -> path.getFileName().toString().matches("economy-[0-9a-f-]{36}\\.json"))
                    .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .sorted(Comparator.comparingLong(path -> { try { return Files.getLastModifiedTime(path).toMillis(); } catch (IOException ignored) { return Long.MAX_VALUE; } })).toList();
        }
        for (int i = 0; i < files.size() - 8; i++) for (var suffix : List.of("", ".mmd", ".txt")) Files.deleteIfExists(Path.of(files.get(i) + suffix));
    }
    private static String status(MinecraftServer server) {
        var task = EXPORTS.get(server); return task == null ? "No economy graph export" : task.status + (task.done.isDone() ? "" : " I/O pending");
    }
    private static int reply(CommandSourceStack source, String text) { source.sendSuccess(() -> Component.literal(text), false); return 1; }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        var task = EXPORTS.remove(event.getServer()); if (task == null) return;
        try { task.done.get(10, TimeUnit.SECONDS); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        catch (ExecutionException | TimeoutException failure) { PaleMirrorMod.LOGGER.warn("PMV3_ECONOMY_GRAPH_INCOMPLETE {}", failure.toString()); }
    }
}
