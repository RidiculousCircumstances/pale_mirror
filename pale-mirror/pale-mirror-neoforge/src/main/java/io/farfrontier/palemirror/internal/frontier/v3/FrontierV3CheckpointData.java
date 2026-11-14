package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;

/** Complete native metadata image. Ordinary mutations are RAM changes marked for
 * Minecraft autosave; the stopped world/PG checkpoint is the recovery boundary. */
abstract class FrontierV3CheckpointData extends SavedData {
    private final FrontierV3PhysicalStoreKind kind;
    private final Set<String> tables = new HashSet<>();
    private ServerLevel level;
    private Path path;
    protected FrontierV3CheckpointData(FrontierV3PhysicalStoreKind kind) { this.kind = Objects.requireNonNull(kind); }
    final FrontierV3PhysicalStoreKind storeKind() { return kind; }
    protected final <K,V> Map<K,V> table(String name, Map<K,V> initial) {
        kind.table(name);
        if (!tables.add(name)) throw new IllegalArgumentException("duplicate native table: " + name);
        return new DirtyMap<>(initial);
    }
    static <T extends FrontierV3CheckpointData> T get(ServerLevel level, FrontierV3PhysicalStoreKind kind,
            Supplier<T> fresh, BiFunction<CompoundTag, HolderLookup.Provider, T> decode) {
        Path path = storageFile(level, kind);
        var factory = new SavedData.Factory<T>(() -> {
            // Vanilla logs a failed deserialize and tries the constructor. An existing
            // bad image is not permission to silently create a different owner.
            if (Files.exists(path)) throw new IllegalStateException("native image could not be decoded: " + kind);
            return fresh.get();
        }, decode);
        T data = level.getDataStorage().computeIfAbsent(factory, kind.fileName);
        data.attach(level, path, kind);
        FrontierV3PhysicalStores.register(level, kind, data);
        return data;
    }
    final void attach(ServerLevel selected, Path target, FrontierV3PhysicalStoreKind expected) {
        if (kind != expected || level != null && (level != selected || !path.equals(target)))
            throw new IllegalStateException("native metadata changed its world/store owner");
        if (tables.size() != kind.tables.size()) throw new IllegalStateException("incomplete native table composition: " + kind);
        level = selected; path = target;
    }
    static Path storageFile(ServerLevel level, FrontierV3PhysicalStoreKind kind) {
        return net.minecraft.world.level.dimension.DimensionType.getStorageFolder(level.dimension(),
                level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT))
                .resolve("data").resolve(kind.fileName + ".dat").toAbsolutePath().normalize();
    }
    /** Called only after native actuation stops; pending owner results remain in the image. */
    void beforeShutdown() { }
    final void checkpointSave() {
        if (level == null || path == null) throw new IllegalStateException("unattached native metadata checkpoint");
        writeImage(this, level.registryAccess(), path);
    }
    static void writeImage(SavedData data, HolderLookup.Provider registries, Path path) {
        var root = new CompoundTag(); root.put("data", data.save(new CompoundTag(), registries));
        NbtUtils.addCurrentDataVersion(root);
        try {
            Files.createDirectories(path.getParent());
            net.neoforged.neoforge.common.IOUtilities.writeNbtCompressed(root, path);
            data.setDirty(false);
        } catch (IOException failure) { throw new UncheckedIOException("cannot save native checkpoint: " + path, failure); }
    }
    protected abstract CompoundTag metadata();
    protected String ownerDiagnostic() { return "{}"; }
    final String checkpointDiagnostic() {
        return "{\"mode\":\"WORLD_CHECKPOINT\",\"attached\":" + (level != null)
                + ",\"dirty\":" + isDirty() + ",\"owner\":" + ownerDiagnostic() + "}";
    }
    private final class DirtyMap<K,V> extends AbstractMap<K,V> {
        private final Map<K,V> values;
        DirtyMap(Map<K,V> initial) { values = new LinkedHashMap<>(initial); }
        @Override public Set<Entry<K,V>> entrySet() { return Collections.unmodifiableMap(values).entrySet(); }
        @Override public V get(Object key) { return values.get(key); }
        @Override public boolean containsKey(Object key) { return values.containsKey(key); }
        @Override public V put(K key, V value) {
            Objects.requireNonNull(key); Objects.requireNonNull(value);
            V prior = values.put(key, value); if (!Objects.equals(prior, value)) setDirty(); return prior;
        }
        @Override public V remove(Object key) {
            V prior = values.remove(key); if (prior != null) setDirty(); return prior;
        }
        @Override public void clear() { if (!values.isEmpty()) { values.clear(); setDirty(); } }
    }
}
