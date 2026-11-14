package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import java.util.*;

/** Source-creation facts in the whole world image. Never refill a consumed or replaced source. */
final class FrontierV3InitialSourceLedger extends FrontierV3CheckpointData {
    private static final int MAX_SOURCES = 65_535;
    record Entry(String fingerprint, boolean initialized) {
        Entry { if (fingerprint == null || !fingerprint.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("invalid initial source fingerprint"); }
    }
    private final Map<SubjectId, Entry> sources;
    private FrontierV3InitialSourceLedger(Map<SubjectId, Entry> initial) {
        super(FrontierV3PhysicalStoreKind.INITIAL_SOURCES); sources = table("sources", initial);
    }
    static FrontierV3InitialSourceLedger fresh() { return new FrontierV3InitialSourceLedger(Map.of()); }
    static FrontierV3InitialSourceLedger get(ServerLevel level) {
        return FrontierV3CheckpointData.get(level, FrontierV3PhysicalStoreKind.INITIAL_SOURCES,
                FrontierV3InitialSourceLedger::fresh, FrontierV3InitialSourceLedger::load);
    }
    Optional<Entry> find(SubjectId source, String fingerprint) {
        var entry = sources.get(source);
        if (entry != null && !entry.fingerprint().equals(fingerprint)) throw new IllegalArgumentException("initial source declaration changed; create a new world");
        return Optional.ofNullable(entry);
    }
    boolean initialize(SubjectId source, String fingerprint, java.util.function.BooleanSupplier create) {
        var prior = find(source, fingerprint);
        if (prior.isPresent()) return prior.orElseThrow().initialized();
        if (sources.size() >= MAX_SOURCES) throw new IllegalStateException("initial source capacity exceeded");
        boolean initialized = create.getAsBoolean();
        sources.put(Objects.requireNonNull(source), new Entry(fingerprint, initialized));
        return initialized;
    }
    static FrontierV3InitialSourceLedger load(CompoundTag tag, HolderLookup.Provider ignored) {
        if (tag.getInt("format") != 1 || tag.size() != 2 || !tag.contains("sources", Tag.TAG_LIST)) throw new IllegalArgumentException("unsupported initial source image");
        var rows = tag.getList("sources", Tag.TAG_COMPOUND);
        if (rows.size() != ((ListTag)tag.get("sources")).size() || rows.size() > MAX_SOURCES) throw new IllegalArgumentException("invalid initial source rows");
        var entries = new LinkedHashMap<SubjectId, Entry>();
        for (var raw : rows) {
            var row = (CompoundTag)raw;
            if (row.size() != 3 || !row.contains("source", Tag.TAG_STRING) || !row.contains("fingerprint", Tag.TAG_STRING)
                    || !row.contains("initialized", Tag.TAG_BYTE)) throw new IllegalArgumentException("invalid initial source row");
            if (entries.put(new SubjectId(row.getString("source")), new Entry(row.getString("fingerprint"), row.getBoolean("initialized"))) != null)
                throw new IllegalArgumentException("duplicate initial source creation");
        }
        return new FrontierV3InitialSourceLedger(entries);
    }
    @Override protected CompoundTag metadata() { var tag = new CompoundTag(); tag.putInt("format", 1); return tag; }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider ignored) {
        tag.putInt("format", 1); var rows = new ListTag();
        sources.forEach((id, entry) -> { var row = new CompoundTag(); row.putString("source", id.value()); row.putString("fingerprint", entry.fingerprint());
            row.putBoolean("initialized", entry.initialized()); rows.add(row); });
        tag.put("sources", rows); return tag;
    }
}
