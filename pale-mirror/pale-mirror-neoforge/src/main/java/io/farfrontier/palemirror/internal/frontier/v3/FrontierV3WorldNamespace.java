package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.WorldRegistrationCodec;
import java.nio.file.Files;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

/** Native routing witness for PostgreSQL, not a store of resident/item state or an alternative registration authority. */
final class FrontierV3WorldNamespace extends FrontierV3CheckpointData {
    record Stamp(WorldRegistration declaration, boolean registered) {
        Stamp { Objects.requireNonNull(declaration); }
    }
    private final Map<String, Stamp> namespace;
    private FrontierV3WorldNamespace(Map<String, Stamp> initial) {
        super(FrontierV3PhysicalStoreKind.WORLD_NAMESPACE);
        namespace = table("namespace", initial);
    }
    static FrontierV3WorldNamespace get(ServerLevel level) {
        return FrontierV3CheckpointData.get(level, FrontierV3PhysicalStoreKind.WORLD_NAMESPACE,
                () -> new FrontierV3WorldNamespace(Map.of()), FrontierV3WorldNamespace::load);
    }
    boolean hasRegisteredWorld() {
        var root = namespace.get("root");
        return root != null && root.registered();
    }
    Stamp open(ServerLevel level, CanonicalOwnerId owner, long seed, String bootstrapSha256) {
        if (!owner.world().equals(FrontierV3PhysicalWorld.WORLD_ID)) throw new IllegalArgumentException("namespace belongs to another physical world");
        var retained = namespace.get("root");
        if (retained != null) {
            var expected = new WorldRegistration(owner, retained.declaration().incarnation(), seed, bootstrapSha256);
            if (!retained.declaration().equals(expected)) throw new IllegalStateException("native namespace belongs to another world or genesis; create a new world");
            return retained;
        }
        // Missing address is not evidence of a fresh simulation. Never adopt a
        // legacy save or invent a new DB namespace for already admitted bodies.
        if (Files.exists(level.getServer().getWorldPath(LevelResource.ROOT).resolve("frontier-v3"))
                || Files.exists(storageFile(level, FrontierV3PhysicalStoreKind.ACTORS)))
            throw new IllegalStateException("existing simulation has no persistent-owner namespace; create a new world");
        var stamp = new Stamp(new WorldRegistration(owner, UUID.randomUUID(), seed, bootstrapSha256), false);
        namespace.put("root", stamp); setDirty(); return stamp;
    }
    void registered(WorldRegistration declaration) {
        var before = namespace.get("root");
        if (before == null || !before.declaration().equals(declaration)) throw new IllegalArgumentException("foreign PostgreSQL registration acknowledgement");
        if (!before.registered()) { namespace.put("root", new Stamp(declaration, true)); setDirty(); }
    }
    private static CompoundTag encode(Stamp value) {
        var tag = new CompoundTag(); tag.putByteArray("registration", WorldRegistrationCodec.encode(value.declaration())); tag.putBoolean("registered", value.registered()); return tag;
    }
    static FrontierV3WorldNamespace load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.getInt("format") != 1 || !tag.contains("namespace", Tag.TAG_LIST) || tag.size() != 2) throw new IllegalArgumentException("unsupported native namespace format");
        var rows = (ListTag) tag.get("namespace");
        if (!rows.isEmpty() && rows.getElementType() != Tag.TAG_COMPOUND) throw new IllegalArgumentException("invalid namespace row type");
        if (rows.size() > 1) throw new IllegalArgumentException("multiple native namespaces");
        var result = new LinkedHashMap<String, Stamp>();
        for (var row : rows) {
            var value = (CompoundTag) row;
            if (value.size() != 2 || !value.contains("registration", Tag.TAG_BYTE_ARRAY) || !value.contains("registered", Tag.TAG_BYTE))
                throw new IllegalArgumentException("incomplete native namespace");
            result.put("root", new Stamp(WorldRegistrationCodec.decode(value.getByteArray("registration")), value.getBoolean("registered")));
        }
        return new FrontierV3WorldNamespace(result);
    }
    @Override protected CompoundTag metadata() { var tag = new CompoundTag(); tag.putInt("format", 1); return tag; }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("format", 1); var rows = new ListTag(); namespace.values().forEach(value -> rows.add(encode(value))); tag.put("namespace", rows); return tag;
    }
}
