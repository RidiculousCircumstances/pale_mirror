package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import java.util.function.Supplier;

/** Full native metadata images. Recovery uses the matching stopped world and PG,
 * never a per-effect native journal prefix. */
final class FrontierV3PhysicalStores {
    private record Key(WorldId world, FrontierV3PhysicalStoreKind kind) { }
    private record Entry(Object owner, Runnable quiesce, Runnable save, Supplier<String> diagnostic) { }
    private static final Map<ServerLevel, Map<Key, Entry>> STORES = new IdentityHashMap<>();
    private FrontierV3PhysicalStores() { }
    static void register(ServerLevel level, FrontierV3PhysicalStoreKind kind, FrontierV3CheckpointData ledger) {
        register(level, FrontierV3PhysicalWorld.WORLD_ID, kind, ledger,
                ledger::beforeShutdown, ledger::checkpointSave, ledger::checkpointDiagnostic);
    }
    static void register(ServerLevel level, WorldId world, FrontierV3PhysicalStoreKind kind, Object owner,
            Runnable save, Supplier<String> diagnostic) {
        register(level, world, kind, owner, () -> { }, save, diagnostic);
    }
    private static void register(ServerLevel level, WorldId world, FrontierV3PhysicalStoreKind kind, Object owner,
            Runnable quiesce, Runnable save, Supplier<String> diagnostic) {
        Objects.requireNonNull(world); Objects.requireNonNull(kind); Objects.requireNonNull(owner);
        var entries = STORES.computeIfAbsent(level, ignored -> new LinkedHashMap<>());
        var prior = entries.putIfAbsent(new Key(world, kind), new Entry(owner, quiesce, save, diagnostic));
        if (prior != null && prior.owner != owner) throw new IllegalStateException("competing native metadata owner: " + world + "/" + kind);
    }
    /** Native effects have stopped and accepted PG writes have drained. An older
     * asynchronous vanilla save must finish before the final metadata image. */
    static void finish(MinecraftServer server) {
        var owned = STORES.keySet().stream().filter(level -> level.getServer() == server).toList();
        for (var level : owned) STORES.get(level).values().forEach(entry -> entry.quiesce.run());
        net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
        for (var level : owned) STORES.get(level).values().forEach(entry -> entry.save.run());
        owned.forEach(STORES::remove);
    }
    static String diagnostic(ServerLevel level) {
        var entries = STORES.get(level);
        if (entries == null) return "[]";
        return entries.entrySet().stream().map(entry -> "{\"world\":\"" + FrontierV3ServerDiagnostic.quote(entry.getKey().world.value())
                + "\",\"kind\":\"" + entry.getKey().kind.name() + "\",\"checkpoint\":" + entry.getValue().diagnostic.get() + "}")
                .collect(java.util.stream.Collectors.joining(",", "[", "]"));
    }
}
