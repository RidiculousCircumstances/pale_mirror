package io.farfrontier.palemirror.frontier.v3.model.forestry;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import java.util.*;

/** Immutable successful generation fact, never a certificate that every log still exists. */
public record TreeDescriptor(TreeId id, long generation, String provider, String species,
                             BlockPosition origin, TreeBlocks logs) {
    public TreeDescriptor {
        Objects.requireNonNull(id); Objects.requireNonNull(origin); Objects.requireNonNull(logs);
        if (generation < 1 || !key(provider) || !key(species) || logs.indexOf(origin, origin) < 0)
            throw new IllegalArgumentException("tree needs complete generation provenance and a declared trunk origin");
    }
    private static boolean key(String value) { return value != null && value.matches("[a-z0-9_]+:[a-z0-9_./-]+"); }
    /** One trunk that generation built in two placements: a taller tree at an occupied origin adds only the
     * logs above the first. Taken apart, felling the lower part would leave the upper one in the air. */
    public Optional<TreeDescriptor> continuedBy(String kind, Map<BlockPosition, BlockExtraction.Block> added) {
        int lowest = added.keySet().stream().mapToInt(BlockPosition::y).min().orElseThrow();
        if (!species.equals(kind) || logs.size() + added.size() > BlockExtractionBatch.MAX_BLOCKS
                || added.keySet().stream().filter(point -> point.y() == lowest).noneMatch(point -> logs.indexOf(origin, point.offset(0, -1, 0)) >= 0)
                || added.keySet().stream().anyMatch(point -> logs.indexOf(origin, point) >= 0 || Math.abs((long) point.x() - origin.x()) > 127
                    || Math.abs((long) point.y() - origin.y()) > 127 || Math.abs((long) point.z() - origin.z()) > 127)) return Optional.empty();
        var whole = new HashMap<>(added);
        for (int i = 0; i < logs.size(); i++) whole.put(logs.position(origin, i), logs.block(i));
        return Optional.of(new TreeDescriptor(id, generation, provider, species, origin, TreeBlocks.capture(origin, whole)));
    }
    /** Declares a place in a planted grove. Its first generation is only the shape a sapling there will grow into. */
    public static final String GROVE = "pale_mirror:grove";
    public boolean inGrove() { return provider.equals(GROVE); }
    public boolean awaitsPlanting() { return inGrove() && generation == 1; }
    /** The tree grown again on the same roots: a new generation, never the old one restored. */
    public TreeDescriptor nextGeneration() { return new TreeDescriptor(id, Math.incrementExact(generation), provider, species, origin, logs); }
    public boolean grewFrom(TreeDescriptor earlier) {
        return id.equals(earlier.id) && generation >= earlier.generation && provider.equals(earlier.provider) && species.equals(earlier.species)
                && origin.equals(earlier.origin) && logs.equals(earlier.logs);
    }
    /** Where its saplings stand: the origin, or all four cells of a two by two trunk. */
    public Set<Integer> roots() {
        for (int dx = -1; dx <= 0; dx++) for (int dz = -1; dz <= 0; dz++) {
            var square = new TreeSet<Integer>();
            for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) square.add(logs.indexOf(origin, origin.offset(dx + x, 0, dz + z)));
            if (square.first() >= 0) return Collections.unmodifiableSet(square);
        }
        return Set.of(logs.indexOf(origin, origin));
    }
    public BlockExtraction.Block sapling() { return new BlockExtraction.Block(species + "_sapling", Map.of("stage", "0")); }
    public ForestRegion owningRegion() { return ForestRegion.containing(origin); }
    public Set<ForestRegion> footprint() {
        var result = new TreeSet<ForestRegion>();
        for (int i = 0; i < logs.size(); i++) result.add(ForestRegion.containing(logs.position(origin, i)));
        return Collections.unmodifiableSet(result);
    }
}
