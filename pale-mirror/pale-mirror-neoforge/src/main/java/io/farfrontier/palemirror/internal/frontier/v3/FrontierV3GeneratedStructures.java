package io.farfrontier.palemirror.internal.frontier.v3;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.nbt.*;
import java.util.*;

/** Immutable chunk-generation provenance. Runtime loss/repair witnesses overlay it;
 * this record never changes, restores a block, or owns a running construction job. */
public record FrontierV3GeneratedStructures(String provider, String configuration, long seed,
                                           Map<BlockPos, GrayboxCell> cells) {
    // Keep Minecraft's DynamicOps bridge, but avoid a RecordCodecBuilder pipeline
    // for every block of every chunk load. The wire fields and tags stay identical.
    public static final Codec<FrontierV3GeneratedStructures> CODEC = CompoundTag.CODEC.comapFlatMap(
            FrontierV3GeneratedStructures::decode, FrontierV3GeneratedStructures::encode);

    private record Target(int kind, String owner) { }

    private static DataResult<FrontierV3GeneratedStructures> decode(CompoundTag tag) {
        try {
            require(tag, "provider", Tag.TAG_STRING); require(tag, "configuration", Tag.TAG_STRING);
            require(tag, "seed", Tag.TAG_ANY_NUMERIC); require(tag, "cells", Tag.TAG_LIST);
            var list = (ListTag) tag.get("cells");
            if (!list.isEmpty() && list.getElementType() != Tag.TAG_COMPOUND)
                throw new IllegalArgumentException("initial structure cells must be compounds");
            var cells = new HashMap<BlockPos, GrayboxCell>();
            // Receipt-local dictionaries do not retain worlds or raw NBT. Repeated
            // materials and owners are validated once, not once per occupied block.
            var materials = new HashMap<String, StructureMaterial>();
            var targets = new HashMap<Target, PhysicalDeltaSemanticTarget>();
            for (var entry : list) {
                var cell = (CompoundTag) entry;
                require(cell, "position", Tag.TAG_ANY_NUMERIC); require(cell, "owner", Tag.TAG_STRING);
                require(cell, "target", Tag.TAG_ANY_NUMERIC); require(cell, "material", Tag.TAG_STRING);
                require(cell, "part", Tag.TAG_ANY_NUMERIC);
                var p = BlockPos.of(cell.getLong("position"));
                var target = targets.computeIfAbsent(new Target(cell.getInt("target"), cell.getString("owner")),
                        value -> new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.fromWireTag(value.kind()), new SubjectId(value.owner())));
                var material = materials.computeIfAbsent(cell.getString("material"), StructureMaterial::require);
                var value = new GrayboxCell(new BlockPosition(p.getX(), p.getY(), p.getZ()), target, material,
                        FrontierWireTags.require(GrayboxSemanticPart.class, cell.getInt("part")));
                if (cells.putIfAbsent(p, value) != null) throw new IllegalArgumentException("duplicate initial structure cell");
            }
            return DataResult.success(new FrontierV3GeneratedStructures(tag.getString("provider"), tag.getString("configuration"), tag.getLong("seed"), cells));
        } catch (IllegalArgumentException invalid) {
            return DataResult.error(invalid::getMessage);
        }
    }

    private static void require(CompoundTag tag, String key, int type) {
        if (!tag.contains(key, type)) throw new IllegalArgumentException("missing or invalid initial structure field: " + key);
    }

    private static CompoundTag encode(FrontierV3GeneratedStructures value) {
        var tag = new CompoundTag();
        tag.putString("provider", value.provider()); tag.putString("configuration", value.configuration()); tag.putLong("seed", value.seed());
        var cells = new ListTag();
        var materials = new HashMap<StructureMaterial, String>();
        for (var cell : value.cells().values()) {
            var item = new CompoundTag(); var p = cell.position();
            item.putLong("position", BlockPos.asLong(p.x(), p.y(), p.z())); item.putString("owner", cell.ownerId().value());
            item.putInt("target", cell.semanticTarget().kind().wireTag());
            item.putString("material", materials.computeIfAbsent(cell.material(), StructureMaterial::wireIdentity));
            item.putInt("part", cell.semanticPart().wireTag()); cells.add(item);
        }
        tag.put("cells", cells);
        return tag;
    }

    public FrontierV3GeneratedStructures {
        if (provider == null || provider.isBlank() || configuration == null || configuration.isBlank())
            throw new IllegalArgumentException("initial fabric requires provider and configuration");
        cells.forEach((position, cell) -> {
            var p = cell.position();
            if (!position.equals(new BlockPos(p.x(), p.y(), p.z())))
                throw new IllegalArgumentException("generated structure address differs from its declaration");
        });
        cells = Collections.unmodifiableMap(index(cells.values()));
    }
    private static Map<BlockPos, GrayboxCell> index(Collection<GrayboxCell> cells) {
        var indexed = new HashMap<BlockPos, GrayboxCell>();
        for (var cell : cells) {
            var p = cell.position();
            if (indexed.put(new BlockPos(p.x(), p.y(), p.z()), cell) != null)
                throw new IllegalArgumentException("duplicate initial structure cell");
        }
        return indexed;
    }
    public static Optional<FrontierV3GeneratedStructures> loaded(ServerLevel level, BlockPos position) {
        var chunk = level.getChunkSource().getChunkNow(position.getX() >> 4, position.getZ() >> 4);
        return chunk == null || !chunk.hasData(io.farfrontier.palemirror.internal.world.GeologyRegistration.STRUCTURES)
                ? Optional.empty() : chunk.getData(io.farfrontier.palemirror.internal.world.GeologyRegistration.STRUCTURES);
    }
    static FrontierV3GrayboxLedger.Claim claim(ServerLevel level, BlockPos position) {
        return loaded(level, position).map(value -> value.cells().get(position)).map(FrontierV3GeneratedStructures::claim).orElse(null);
    }
    static FrontierV3GrayboxLedger.Claim claim(GrayboxCell cell) {
        return new FrontierV3GrayboxLedger.Claim(cell.ownerId().value(), cell.semanticTarget().kind().wireTag(),
                cell.material().wireIdentity(), cell.semanticPart().name(), 0, false);
    }
}
