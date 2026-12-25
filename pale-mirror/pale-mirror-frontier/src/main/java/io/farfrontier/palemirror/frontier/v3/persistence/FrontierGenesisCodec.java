package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import java.io.*;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.FrontierValueCodec.*;

/** Immutable generation input. Runtime state and process inventories have no representation here. */
public final class FrontierGenesisCodec {
    private static final int FORMAT = 1, MAX_BYTES = 192 * 1024 * 1024;
    private FrontierGenesisCodec() { }

    public record Image(FrontierBootstrap bootstrap, ForestState forest) {
        public Image {
            Objects.requireNonNull(bootstrap);
            Objects.requireNonNull(forest).requireGenesis(bootstrap.ruleset().forestry().source());
        }
    }

    public static byte[] encode(Image image) {
        try (var bytes = new ByteArrayOutputStream(); var out = new DataOutputStream(bytes)) {
            var bootstrap = image.bootstrap();
            out.writeByte(FORMAT); writeString(out, bootstrap.worldId().value()); out.writeLong(bootstrap.seed());
            writeString(out, bootstrap.ruleset().id()); out.writeInt(bootstrap.ruleset().schemaVersion());
            writeString(out, bootstrap.ruleset().contentSha256());
            TerrainSurfacePlanCodec.write(out, bootstrap.terrain());
            SettlementLayoutManifestCodec.write(out, bootstrap);
            InitialFieldLayoutManifestCodec.write(out, bootstrap.initialFieldLayouts());
            out.writeInt(image.forest().regions().size());
            for (var region : image.forest().regions().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                out.writeInt(region.getKey().x()); out.writeInt(region.getKey().z()); out.writeInt(region.getValue().size());
                for (var tree : region.getValue().values().stream().sorted(Comparator.comparing(value -> value.declaration().id())).toList())
                    TreeDescriptorCodec.write(out, tree.declaration());
            }
            out.flush();
            if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("genesis image exceeds bound");
            return bytes.toByteArray();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }

    public static Image decode(byte[] bytes) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("genesis image exceeds bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readUnsignedByte() != FORMAT) throw new IllegalArgumentException("unsupported immutable genesis format");
            var world = new WorldId(readString(in)); long seed = in.readLong();
            var rules = FrontierRulesets.require(readString(in), in.readInt(), readString(in));
            var terrain = TerrainSurfacePlanCodec.read(in, rules.genesis().sitePreparation());
            var layouts = SettlementLayoutManifestCodec.read(in);
            var fields = InitialFieldLayoutManifestCodec.read(in);
            var bootstrap = FrontierBootstrapCache.resolve(world, seed, rules, terrain, fields, layouts);
            int regions = in.readInt();
            if (regions < 0 || regions > ForestState.MAX_REGIONS) throw new IllegalArgumentException("invalid genesis forest region count");
            var forest = new HashMap<ForestRegion, Map<TreeId, ForestTree>>();
            for (int i = 0; i < regions; i++) {
                var region = new ForestRegion(in.readInt(), in.readInt()); int count = in.readInt();
                if (count < 1 || count > ForestState.MAX_TREES_PER_REGION) throw new IllegalArgumentException("invalid genesis tree count");
                var trees = new HashMap<TreeId, ForestTree>();
                for (int t = 0; t < count; t++) {
                    var tree = ForestTree.initial(TreeDescriptorCodec.read(in));
                    if (trees.putIfAbsent(tree.declaration().id(), tree) != null) throw new IllegalArgumentException("duplicate genesis tree");
                }
                if (forest.putIfAbsent(region, trees) != null) throw new IllegalArgumentException("duplicate genesis forest region");
            }
            if (in.available() != 0) throw new IllegalArgumentException("trailing immutable genesis data");
            return new Image(bootstrap, new ForestState(forest));
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
}
