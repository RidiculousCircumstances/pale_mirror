package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3JournalNbt.*;

/** Storage protocol only. Families declare their tables, record codec and physical fences. */
abstract class FrontierV3JournaledSavedData extends SavedData implements FrontierV3NativeAutosave.Target {
    /** Current immutable record's exact submitted prefix, independent of unrelated rows. */
    interface RecordedTable<K, V> extends Map<K, V> { boolean durable(K key); }
    private final FrontierV3PhysicalStoreKind kind;
    interface StoredTable {
        int index();
        CompoundTag merge(Map<String,CompoundTag> fragments);
        void collect(Map<String,byte[]> updates) throws IOException;
        void accept();
        default void submitted(java.util.concurrent.CompletableFuture<Long> receipt) { accept(); }
    }
    private final List<StoredTable> tables = new ArrayList<>();
    private FrontierV3PhysicalJournal store;
    private Path path;
    private ServerLevel level;
    private boolean declared;
    private java.util.concurrent.CompletableFuture<Long> pendingWrite = java.util.concurrent.CompletableFuture.completedFuture(0L);
    /** A local durability prefix, not permission to execute or a persisted domain identity. */
    static final class DurabilityFence {
        private final FrontierV3JournaledSavedData owner;
        private final Map<String, byte[]> rows;
        private boolean confirmed;
        private DurabilityFence(FrontierV3JournaledSavedData owner, Map<String, byte[]> rows) {
            this.owner = owner; this.rows = rows;
        }
    }
    private io.farfrontier.palemirror.frontier.v3.api.WorldId worldId;
    private net.minecraft.resources.ResourceLocation dimension;

    protected FrontierV3JournaledSavedData(FrontierV3PhysicalStoreKind kind) { this.kind = Objects.requireNonNull(kind); }

    /** Exact scalar records may become durable before unrelated sections of an image.
     * This proves storage only; the effect owner must still validate current authority. */
    final DurabilityFence scalarDurabilityFence(String tableName, Map<String, CompoundTag> records) {
        int table = kind.table(tableName).wireTag();
        if (records.size() > 4096) throw new IllegalArgumentException("unbounded physical record fence");
        var rows = new LinkedHashMap<String, byte[]>();
        try {
            for (var entry : records.entrySet()) {
                var row = new CompoundTag(); row.putInt("table", table); row.putString("key", entry.getKey());
                row.putString("part", ""); row.put("record", entry.getValue());
                rows.put(address(table, entry.getKey(), ""), encode(row));
            }
        } catch (IOException failure) { throw new UncheckedIOException("physical record fence capture failed", failure); }
        return new DurabilityFence(this, Collections.unmodifiableMap(rows));
    }
    private boolean satisfied(DurabilityFence fence) throws IOException {
        if (fence.confirmed) return true;
        for (var row : fence.rows.entrySet()) {
            byte[] durable = store.read(row.getKey());
            if (durable == null || !FrontierV3JournalNbt.same(durable, row.getValue())) return false;
        }
        // Durability is historical. Later SETTLED records must not revoke the
        // proved PREPARED window; current execution authority is checked separately.
        fence.confirmed = true;
        return true;
    }
    /** New unrelated writes cannot move a caller's captured prefix into the future. */
    final boolean durable(DurabilityFence fence) {
        if (fence.owner != this) throw new IllegalArgumentException("foreign physical durability fence");
        try {
            store.checkHealthy(); store.advanceWrites();
            if (satisfied(fence)) return true;
            persistAsync();
            return satisfied(fence);
        } catch (IOException failure) { throw new UncheckedIOException("physical durability prefix failed", failure); }
    }
    final FrontierV3PhysicalStoreKind storeKind() { return kind; }
    /** Explicit family composition choice, not a runtime type inference. */
    boolean pagedRecovery() { return false; }
    void attachedJournal(FrontierV3PhysicalJournal journal) throws IOException { }
    protected final <K,V> Map<K,V> pagedTable(String name, Map<K,V> initial, Function<K,String> key,
            Function<String,K> parse, BiFunction<K,V,CompoundTag> encode, BiFunction<K,CompoundTag,V> decode) {
        int index = kind.table(name).wireTag();
        if (tables.stream().anyMatch(table -> table.index() == index)) throw new IllegalArgumentException("duplicate physical table");
        var table = new FrontierV3PagedJournalTable<>(index, initial, key, parse, encode, decode, () -> store, this::setDirty);
        tables.add(table); return table;
    }
    /** Families choose a storage layout explicitly, never by inspecting a row's business meaning. */
    FrontierV3PhysicalJournal openJournal(Path path) throws IOException {
        return FrontierV3JournalStore.open(path, FrontierV3JournalStore.PHYSICAL);
    }
    interface Fragments<K,V> {
        Map<String, CompoundTag> split(K key, V value);
        CompoundTag merge(Map<String, CompoundTag> fragments);
        default void retire(K key) { }
    }
    protected final <K, V> Map<K, V> table(String name, Map<K, V> initial,
                                           Function<K, String> key, BiFunction<K, V, CompoundTag> encode) {
        return fragmentedTable(name, initial, key, new Fragments<>() {
            public Map<String, CompoundTag> split(K identity, V value) { return Map.of("", encode.apply(identity, value)); }
            public CompoundTag merge(Map<String, CompoundTag> parts) {
                if (!parts.keySet().equals(Set.of(""))) throw new IllegalStateException("invalid scalar physical record");
                return parts.get("");
            }
        });
    }
    protected final <K,V> RecordedTable<K,V> fragmentedTable(String name, Map<K,V> initial, Function<K,String> key, Fragments<K,V> codec) {
        int index = kind.table(name).wireTag();
        if (index < 0 || tables.stream().anyMatch(table -> table.index() == index))
            throw new IllegalArgumentException("undeclared or duplicate physical table: " + name);
        var table = new Table<K, V>(index, initial, key, codec, (identity, value) -> true);
        tables.add(table); return table;
    }

    /** Transitional families can retain live rows without writing those rows to the old journal. */
    protected final <K,V> Map<K,V> checkpointRows(String name, Map<K,V> initial, Function<K,String> key,
            BiFunction<K,V,CompoundTag> encode, BiPredicate<K,V> journalled) {
        int index = kind.table(name).wireTag();
        if (tables.stream().anyMatch(table -> table.index() == index)) throw new IllegalArgumentException("duplicate physical table");
        var table = new Table<K,V>(index, initial, key, new Fragments<>() {
            public Map<String,CompoundTag> split(K identity,V value) { return Map.of("",encode.apply(identity,value)); }
            public CompoundTag merge(Map<String,CompoundTag> parts) {
                if (!parts.keySet().equals(Set.of(""))) throw new IllegalStateException("invalid scalar physical record");
                return parts.get("");
            }
        }, journalled);
        tables.add(table); return table;
    }
    /** A stopped joint checkpoint may supply current continuation state, never a per-effect recovery tail. */
    CompoundTag checkpointRecovery(Path path, CompoundTag journal, HolderLookup.Provider registries) throws IOException { return journal; }

    static <T extends FrontierV3JournaledSavedData> T get(ServerLevel level, FrontierV3PhysicalStoreKind kind,
            Supplier<T> fresh, BiFunction<CompoundTag, HolderLookup.Provider, T> decode) {
        Supplier<T> recover = () -> {
            Path path = storageFile(level, kind);
            try {
                T composition = fresh.get();
                var store = composition.openJournal(path);
                T ledger = recover(composition, store, path, FrontierV3PhysicalWorld.WORLD_ID.value(), level.dimension().location().toString(), decode, level.registryAccess());
                if (ledger.storeKind() != kind) throw new IOException("physical adapter/store kind mismatch");
                ledger.attach(level, path, store);
                return ledger;
            } catch (IOException error) { throw new UncheckedIOException("unable to recover " + kind, error); }
        };
        // Both paths use complete recovery. Vanilla's failed-load fallback cannot invent empty state.
        T ledger = level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(recover,
                (ignored, registries) -> recover.get(), DataFixTypes.SAVED_DATA_COMMAND_STORAGE), kind.fileName);
        // Vanilla storage retains this exact already-attached owner. Resolve its
        // filesystem binding once at hydration, not on every block/actor lookup.
        ledger.requireLevel(level, kind);
        FrontierV3PhysicalStores.register(level, kind, ledger);
        ledger.checkHealthy();
        return ledger;
    }

    final void requireLevel(ServerLevel expected, FrontierV3PhysicalStoreKind declaredKind) {
        if (level != expected || kind != declaredKind || path == null || store == null)
            throw new IllegalStateException("physical store lookup has a foreign or incomplete binding");
    }

    final void attach(ServerLevel level, Path path, FrontierV3PhysicalJournal store) {
        attachLevel(level, path);
        attachJournal(path, FrontierV3PhysicalWorld.WORLD_ID, level.dimension().location(), store);
    }
    final void attachJournal(Path path, io.farfrontier.palemirror.frontier.v3.api.WorldId world,
            net.minecraft.resources.ResourceLocation dimension, FrontierV3PhysicalJournal store) {
        if (this.worldId != null && (!this.worldId.equals(world) || !this.dimension.equals(dimension) || !this.path.equals(path)))
            throw new IllegalStateException("physical journal changed binding");
        this.path = path.toAbsolutePath().normalize(); this.worldId = Objects.requireNonNull(world);
        this.dimension = Objects.requireNonNull(dimension); this.store = store;
        try {
            declared = store.read("$meta") != null;
            if (declared) tables.forEach(StoredTable::accept);
            attachedJournal(store);
        } catch (IOException failure) { throw new UncheckedIOException("physical journal attachment failed", failure); }
        setDirty(false);
    }
    final void attachLevel(ServerLevel value, Path selected) {
        if (level != null && (level != value || !path.equals(selected))) throw new IllegalStateException("physical store changed owner");
        if (tables.size() != kind.tables.size()) throw new IllegalStateException("incomplete physical table composition: " + kind);
        level = value; path = selected;
    }
    static Path storageFile(ServerLevel level, FrontierV3PhysicalStoreKind kind) {
        return net.minecraft.world.level.dimension.DimensionType.getStorageFolder(level.dimension(),
                level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT))
                .resolve("data").resolve(kind.fileName + ".dat").toAbsolutePath().normalize();
    }
    final void checkHealthy() {
        try { if (store != null) store.checkHealthy(); }
        catch (IOException failure) { throw new UncheckedIOException("physical store failed: " + kind, failure); }
    }
    void persist(ServerLevel level) {
        if (this.level != level) throw new IllegalArgumentException("foreign physical ledger");
        save(path.toFile(), level.registryAccess());
    }
    /** Submitted paged rows stay readable independently of bounded cache eviction. */
    final java.util.concurrent.CompletableFuture<Long> persistAsync(ServerLevel level) {
        if (this.level != level) throw new IllegalArgumentException("foreign physical ledger");
        return persistAsync();
    }
    final java.util.concurrent.CompletableFuture<Long> persistAsync() {
        try {
            if (store == null || worldId == null || dimension == null) throw new IllegalStateException("unbound async physical journal");
            store.checkHealthy();
            store.advanceWrites();
            // At most one captured paged image; later edits remain dirty for the next
            // submission, not silently covered by the older receipt.
            if (pagedRecovery() && !pendingWrite.isDone()) return pendingWrite;
            if (!isDirty() && declared) return pendingWrite;
            var updates = pendingUpdates();
            pendingWrite = store.appendAsync(updates);
            declared = true; tables.forEach(table -> table.submitted(pendingWrite)); setDirty(false);
            submitted(pendingWrite);
            return pendingWrite;
        } catch (IOException failure) { throw new UncheckedIOException("unable to submit " + kind, failure); }
    }
    final boolean durableReady() {
        try { if (store != null) store.advanceWrites(); }
        catch (IOException failure) { throw new UncheckedIOException("physical write continuation failed", failure); }
        if (!pendingWrite.isDone()) return false;
        awaitPendingWrite(); return true;
    }
    /** Receipt-driven live admission; pending newer edits cannot borrow an older receipt. */
    final boolean prepareDurable(ServerLevel level) {
        persistAsync(level);
        return !isDirty() && durableReady();
    }
    /** Immutable durability prefix for owner-issued permissions in this submitted image. */
    protected void submitted(java.util.concurrent.CompletableFuture<Long> receipt) { }
    private void awaitPendingWrite() {
        try { if (store != null) store.awaitWrites(); pendingWrite.join(); }
        catch (IOException failure) { throw new UncheckedIOException("physical journal continuation failed", failure); }
        catch (java.util.concurrent.CompletionException failed) {
            throw new UncheckedIOException("physical journal force failed: " + kind, new IOException(failed.getCause()));
        }
    }
    private Map<String, byte[]> pendingUpdates() throws IOException {
        var updates = new TreeMap<String, byte[]>();
        var meta = new CompoundTag(); meta.putInt("kind", kind.wireTag);
        meta.putString("world", worldId.value()); meta.putString("dimension", dimension.toString());
        meta.put("payload", metadata()); updates.put("$meta", encode(meta));
        for (StoredTable table : tables) table.collect(updates);
        return updates;
    }
    @Override public final void submitAutosave(File file, HolderLookup.Provider registries) {
        Path target = file.toPath().toAbsolutePath().normalize();
        if (path == null || !path.equals(target)) throw new IllegalArgumentException("foreign implicit physical store save");
        persistAsync(); // This is a submission, never proof that an effect may proceed.
    }
    @Override public final void save(File file, HolderLookup.Provider registries) {
        try {
            Path target = file.toPath().toAbsolutePath().normalize();
            if (path != null && !path.equals(target)) throw new IllegalArgumentException("physical store changed path");
            if (worldId == null || dimension == null) throw new IllegalStateException("physical ledger has no declared journal binding");
            if (store == null) store = openJournal(target);
            store.checkHealthy();
            awaitPendingWrite(); // A prior submitted clean image is not yet a durable image.
            if (!isDirty() && declared) return;
            var updates = pendingUpdates();
            long sequence = store.append(updates); // Dirty state is accepted only after the journal force receipt.
            declared = true;
            tables.forEach(StoredTable::accept); setDirty(false);
            submitted(java.util.concurrent.CompletableFuture.completedFuture(sequence));
        } catch (IOException failure) { throw new UncheckedIOException("unable to persist " + kind, failure); }
    }
    /** Small family metadata only; list/table content must not be rebuilt here. */
    protected abstract CompoundTag metadata();
    /** Read-only bounded owner metrics; never hydrate lazy world tables for diagnostics. */
    protected String ownerDiagnostic() { return "{}"; }
    final String journalDiagnostic() {
        if (store == null) return "{\"attached\":false}";
        var p = store.pressure();
        return "{\"attached\":true,\"durableSequence\":" + p.durableSequence()
                + ",\"checkpointSequence\":" + p.checkpointSequence() + ",\"queuedWrites\":" + p.queuedWrites()
                + ",\"queuedBytes\":" + p.queuedBytes() + ",\"retainedBytes\":" + p.retainedBytes()
                + ",\"forcedGroups\":" + p.forcedGroups() + ",\"appendedBytes\":" + p.appendedBytes()
                + "," + store.layoutDiagnostic() + ",\"owner\":" + ownerDiagnostic() + "}";
    }
    private final FrontierV3DurableContinuations durableContinuations = new FrontierV3DurableContinuations();
    final void afterDurable(java.util.concurrent.CompletableFuture<Long> receipt, Runnable continuation) {
        durableContinuations.add(receipt, continuation);
    }
    final void advance(ServerLevel level) {
        persistAsync(level);
        durableContinuations.advance();
    }
    /** Called only when the registered owner is quiescing, never by an ordinary save. */
    void beforeShutdown() { }
    final void finish() {
        if (level == null) save(path.toFile(), null); else persist(level);
        durableContinuations.finish();
        try { if (store != null) store.awaitCheckpoint(); }
        catch (IOException failure) { throw new UncheckedIOException("physical checkpoint failed: " + kind, failure); }
    }
    final CompoundTag hydrate(Map<String, byte[]> rows, String world, String dimension) throws IOException {
        byte[] raw = rows.get("$meta");
        if (raw == null) throw new IOException("missing physical store declaration");
        CompoundTag meta = decode(raw);
        if (!meta.contains("kind", Tag.TAG_INT) || meta.getInt("kind") != kind.wireTag
                || !meta.getString("world").equals(world) || !meta.getString("dimension").equals(dimension)
                || !meta.contains("payload", Tag.TAG_COMPOUND)) throw new IOException("physical store identity mismatch");
        CompoundTag image = meta.getCompound("payload").copy();
        Map<Integer, Map<String, Map<String, CompoundTag>>> grouped = new HashMap<>();
        for (var entry : rows.entrySet()) {
            if (entry.getKey().equals("$meta")) continue;
            CompoundTag row = decode(entry.getValue()); int table = row.getInt("table");
            if (!row.contains("table", Tag.TAG_INT) || !row.contains("key", Tag.TAG_STRING)
                    || !row.contains("part", Tag.TAG_STRING) || !row.contains("record", Tag.TAG_COMPOUND)
                    || !entry.getKey().equals(address(table, row.getString("key"), row.getString("part"))))
                throw new IOException("invalid physical table row");
            kind.table(table); // Reject an unknown tag before family hydration.
            var parts = grouped.computeIfAbsent(table, ignored -> new TreeMap<>())
                    .computeIfAbsent(row.getString("key"), ignored -> new TreeMap<>());
            if (parts.putIfAbsent(row.getString("part"), row.getCompound("record")) != null)
                throw new IOException("duplicate physical fragment");
        }
        for (StoredTable table : tables) {
            var values = new ListTag();
            for (var parts : grouped.getOrDefault(table.index(), Map.of()).values()) values.add(table.merge(parts));
            image.put(kind.table(table.index()).name(), values);
        }
        return image;
    }
    /** Complete checkpoint+tail read; offline consumers never read a checkpoint alone. */
    static <T extends FrontierV3JournaledSavedData> T readFile(Path path, String world, String dimension,
            Supplier<T> fresh, BiFunction<CompoundTag, HolderLookup.Provider, T> decode, HolderLookup.Provider registries) {
        try {
            T composition = fresh.get(); var store = composition.openJournal(path);
            T value = recover(composition, store, path, world, dimension, decode, registries);
            if (value.pagedRecovery()) value.attachJournal(path, new io.farfrontier.palemirror.frontier.v3.api.WorldId(world),
                    net.minecraft.resources.ResourceLocation.parse(dimension), store);
            return value;
        } catch (IOException failure) { throw new UncheckedIOException("physical recovery failed: " + path, failure); }
    }
    private static <T extends FrontierV3JournaledSavedData> T recover(T composition, FrontierV3PhysicalJournal store, Path path,
            String world, String dimension, BiFunction<CompoundTag,HolderLookup.Provider,T> decode,
            HolderLookup.Provider registries) throws IOException {
        byte[] header = store.read("$meta");
        if (header == null) {
            if (!store.image().isEmpty()) throw new IOException("missing physical store declaration");
            return composition;
        }
        if (composition.pagedRecovery()) {
            var meta = FrontierV3JournalNbt.decode(header);
            if (!meta.contains("kind", Tag.TAG_INT) || meta.getInt("kind") != composition.storeKind().wireTag
                    || !meta.getString("world").equals(world) || !meta.getString("dimension").equals(dimension)
                    || !meta.contains("payload", Tag.TAG_COMPOUND) || !meta.getCompound("payload").equals(composition.metadata()))
                throw new IOException("paged physical store identity/schema mismatch");
            return composition;
        }
        var rows = store.image(); T value = decode.apply(composition.checkpointRecovery(path, composition.hydrate(rows, world, dimension), registries), registries);
        if (value.storeKind() != composition.storeKind()) throw new IOException("recovered physical adapter kind mismatch");
        value.validateRecoveredRows(rows); return value;
    }
    final void validateRecoveredRows(Map<String,byte[]> rows) throws IOException {
        var expected = new TreeMap<String,byte[]>();
        for (StoredTable table : tables) table.collect(expected);
        var actual = new TreeMap<>(rows); actual.remove("$meta");
        if (!expected.keySet().equals(actual.keySet())) throw new IOException("physical record key/content identity mismatch");
        for (var entry : expected.entrySet())
            if (!same(entry.getValue(), actual.get(entry.getKey()))) throw new IOException("physical record content mismatch: " + entry.getKey());
    }
    static String address(int table, String key, String part) { return table + ":" + key.length() + ":" + key + ":" + part; }
    private final class Table<K, V> extends AbstractMap<K, V> implements StoredTable, RecordedTable<K, V> {
        private final int index;
        private final Map<K, V> values;
        private final Set<K> dirty = new LinkedHashSet<>();
        private final FrontierV3RecordDurability<K> writeReceipts = new FrontierV3RecordDurability<>();
        private final Function<K, String> key;
        private final BiPredicate<K,V> journalled;
        private final Fragments<K,V> codec;
        private final Map<K,Map<String,CompoundTag>> committed = new HashMap<>();
        private final Map<K,Map<String,CompoundTag>> prepared = new HashMap<>();
        Table(int index, Map<K, V> initial, Function<K, String> key, Fragments<K,V> codec, BiPredicate<K,V> journalled) {
            this.index = index; values = new LinkedHashMap<>(initial); this.key = key; this.codec = codec; this.journalled = journalled;
            initial.forEach((identity,value) -> { if (journalled.test(identity,value)) dirty.add(identity); });
        }
        public int index() { return index; }
        public CompoundTag merge(Map<String,CompoundTag> parts) { return codec.merge(parts); }
        @Override public Set<Entry<K, V>> entrySet() { return Collections.unmodifiableMap(values).entrySet(); }
        @Override public V get(Object key) { return values.get(key); }
        @Override public boolean containsKey(Object key) { return values.containsKey(key); }
        @Override public V put(K key, V value) {
            Objects.requireNonNull(key); Objects.requireNonNull(value);
            V prior = values.put(key, value);
            if (!Objects.equals(prior, value) && (journalled.test(key,value) || prior != null && journalled.test(key,prior))) { dirty.add(key); setDirty(); }
            return prior;
        }
        @Override public V remove(Object key) {
            V prior = values.remove(key);
            if (prior != null) { @SuppressWarnings("unchecked") K exact = (K) key; if (journalled.test(exact,prior)) { dirty.add(exact); setDirty(); } }
            return prior;
        }
        @Override public void clear() { dirty.addAll(values.keySet()); if (!values.isEmpty()) setDirty(); values.clear(); }
        public boolean durable(K identity) {
            if (!declared || !values.containsKey(identity) || dirty.contains(identity)) return false;
            return writeReceipts.ready(identity);
        }
        @Override public void submitted(java.util.concurrent.CompletableFuture<Long> receipt) {
            var submitted = java.util.List.copyOf(dirty);
            accept();
            for (var identity : submitted) if (values.containsKey(identity)) writeReceipts.submitted(identity, receipt);
        }
        public void accept() {
            dirty.forEach(writeReceipts::forget);
            if (prepared.isEmpty() && !declared) {
                for (var identity : values.keySet()) if (journalled.test(identity,values.get(identity))) committed.put(identity, codec.split(identity, values.get(identity)));
            } else if (prepared.isEmpty() && declared && committed.isEmpty()) {
                for (var identity : values.keySet()) if (journalled.test(identity,values.get(identity))) committed.put(identity, codec.split(identity, values.get(identity)));
            }
            prepared.forEach((identity, parts) -> { if (parts.isEmpty()) { committed.remove(identity); codec.retire(identity); } else committed.put(identity, parts); });
            prepared.clear(); dirty.clear();
        }
        public void collect(Map<String, byte[]> updates) throws IOException {
            for (K identity : dirty) {
                String encodedKey = key.apply(identity);
                Map<String,CompoundTag> next = values.containsKey(identity) && journalled.test(identity,values.get(identity)) ? codec.split(identity, values.get(identity)) : Map.of();
                var prior = committed.getOrDefault(identity, Map.of());
                prepared.put(identity, next);
                for (String part : prior.keySet())
                    if (!next.containsKey(part)) updates.put(address(index, encodedKey, part), null);
                for (var part : next.entrySet()) {
                    if (part.getValue().equals(prior.get(part.getKey()))) continue;
                    var row = new CompoundTag(); row.putInt("table", index); row.putString("key", encodedKey);
                    row.putString("part", part.getKey()); row.put("record", part.getValue());
                    updates.put(address(index, encodedKey, part.getKey()), encode(row));
                }
            }
        }
    }
}
