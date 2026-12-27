package io.farfrontier.palemirror.frontier.v3.model.forestry;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolRequirement;
import java.util.*;

/** Hashed content and policy. No timers, stock, people or generator instances. */
public record ForestryRules(List<Patch> patches, int reserveItems, int resumeBelowItems,
                            int workersPerSettlement, int cargoItems, long reviewTicks,
                            ToolRequirement tool, List<TreeHarvestProfile> harvests, Optional<StarterEquipment> starterEquipment, Source source,
                            Optional<FoliageClearing> clearing, Optional<Replanting> replanting) {
    public enum Source { AUTHORED_PATCHES, NATIVE_TREES }
    /** The woodcutter who takes a tree's last log sets the saplings its crown dropped. The next generation stands on
     * the same roots after the growth time. Chances are the native ones for a leaf that falls by itself. */
    public record Replanting(long growthTicks, int workUnits, int leavesPerLog, int saplingPermille, Map<String, Integer> rarerSpecies, Optional<Grove> grove) {
        public Replanting(long growthTicks, int workUnits, int leavesPerLog, int saplingPermille, Map<String, Integer> rarerSpecies) {
            this(growthTicks, workUnits, leavesPerLog, saplingPermille, rarerSpecies, Optional.empty());
        }
        public Replanting withGrove(Grove next) { return new Replanting(growthTicks, workUnits, leavesPerLog, saplingPermille, rarerSpecies, Optional.of(next)); }
        public Replanting {
            Objects.requireNonNull(grove); rarerSpecies = Map.copyOf(rarerSpecies);
            if (growthTicks < 1 || workUnits < 1 || workUnits > 10_000 || leavesPerLog < 1 || leavesPerLog > 64 || saplingPermille < 1 || saplingPermille > 1000
                    || rarerSpecies.values().stream().anyMatch(chance -> chance < 1 || chance > 1000)) throw new IllegalArgumentException("invalid tree replanting");
        }
        /** Saplings from the crown of this one generation. The same tree always gives the same number, watched or not. */
        public int saplings(TreeDescriptor tree) { return saplings(tree, tree.generation()); }
        public int saplings(TreeDescriptor tree, long generation) {
            int leaves = Math.clamp((long) tree.logs().size() * leavesPerLog, 40, 200), chance = rarerSpecies.getOrDefault(tree.species(), saplingPermille), found = 0;
            var draw = new java.util.SplittableRandom(tree.id().value().getMostSignificantBits() * 31 + tree.id().value().getLeastSignificantBits() + 0x9E3779B97F4A7C15L * generation);
            for (int leaf = 0; leaf < leaves; leaf++) if (draw.nextInt(1000) < chance) found++;
            return found;
        }
        String canonicalText() { return growthTicks + ":" + workUnits + ":" + leavesPerLog + ":" + saplingPermille + ":" + new TreeMap<>(rarerSpecies)
                + grove.map(value -> ":grove=" + value.canonicalText()).orElse(""); }
    }
    /** Ground a town plants with the saplings it brings home. Its plots share the field lattice, lie outside every
     * town border and as near home as the land allows, but leave the farm its own surroundings.
     * @param plots how many the town keeps
     * @param reach how far from its centre they are looked for
     * @param farmClearance ground around a farm that is worth more under crops
     * @param trunk logs of the smallest grown tree, and {@code spread} of the largest above it */
    public record Grove(int plots, int reach, int farmClearance, int trunk, int spread) {
        public Grove {
            if (plots < 1 || plots > 64 || reach < 32 || reach > 256 || farmClearance < 0 || farmClearance > 256
                    || trunk < 3 || spread < 0 || trunk + spread > 12) throw new IllegalArgumentException("invalid grove");
        }
        String canonicalText() { return plots + ":" + reach + ":" + farmClearance + ":" + trunk + ":" + spread; }
    }
    /** Leaves a woodcutter may cut to reach a covered trunk. They yield nothing. */
    public record FoliageClearing(int maximumBlocks, List<String> foliage) {
        public FoliageClearing {
            foliage = List.copyOf(foliage);
            if (maximumBlocks < 1 || maximumBlocks > 8 || foliage.isEmpty() || foliage.size() > 32 || Set.copyOf(foliage).size() != foliage.size()
                    || foliage.stream().anyMatch(kind -> !kind.matches("[a-z0-9_]+:[a-z0-9_/]+"))) throw new IllegalArgumentException("invalid foliage clearing");
        }
        public boolean permits(String kind, Map<String, String> properties) {
            return foliage.contains(kind) && properties.containsKey("distance") && "false".equals(properties.get("persistent")) && !"true".equals(properties.get("waterlogged"));
        }
        public BlockExtraction.Definition definition(BlockExtraction.Block source, ToolRequirement tool) {
            if (!permits(source.kind(), source.properties())) throw new IllegalArgumentException("foliage is not a permitted natural obstacle");
            return new BlockExtraction.Definition("pale_mirror:clear_" + source.kind().substring(source.kind().indexOf(':') + 1), source,
                    new BlockExtraction.Block("minecraft:air", Map.of()), tool, "minecraft:empty", List.of(), BlockExtraction.OutputPolicy.CLEARING);
        }
        String canonicalText() { return maximumBlocks + ":" + String.join(",", foliage.stream().sorted().toList()); }
    }
    public ForestryRules(List<Patch> patches, int reserveItems, int resumeBelowItems, int workersPerSettlement,
            int cargoItems, long reviewTicks, ToolRequirement tool, List<TreeHarvestProfile> harvests,
            Optional<StarterEquipment> starterEquipment, Source source) {
        this(patches, reserveItems, resumeBelowItems, workersPerSettlement, cargoItems, reviewTicks, tool, harvests, starterEquipment, source, Optional.empty(), Optional.empty());
    }
    public ForestryRules withClearing(FoliageClearing next) {
        return new ForestryRules(patches, reserveItems, resumeBelowItems, workersPerSettlement, cargoItems, reviewTicks, tool, harvests,
                starterEquipment, source, Optional.of(next), replanting);
    }
    public ForestryRules withReplanting(Replanting next) {
        return new ForestryRules(patches, reserveItems, resumeBelowItems, workersPerSettlement, cargoItems, reviewTicks, tool, harvests,
                starterEquipment, source, clearing, Optional.of(next));
    }
    /** Historical producer explicitly declares authored patch ownership. */
    public ForestryRules(List<Patch> patches, int reserveItems, int resumeBelowItems, int workersPerSettlement,
            int cargoItems, long reviewTicks, ToolRequirement tool, List<TreeHarvestProfile> harvests,
            Optional<StarterEquipment> starterEquipment) {
        this(patches,reserveItems,resumeBelowItems,workersPerSettlement,cargoItems,reviewTicks,tool,harvests,
                starterEquipment,Source.AUTHORED_PATCHES);
    }
    public record StarterEquipment(String itemKind, int quantity) {
        public StarterEquipment { if (itemKind == null || !itemKind.matches("[a-z0-9_]+:[a-z0-9_/]+") || quantity < 1 || quantity > 8)
            throw new IllegalArgumentException("invalid explicit forestry startup equipment"); }
    }
    public ForestryRules(List<Patch> patches, int reserveItems, int resumeBelowItems, int workersPerSettlement,
            int cargoItems, long reviewTicks, ToolRequirement tool, List<TreeHarvestProfile> harvests) {
        this(patches, reserveItems, resumeBelowItems, workersPerSettlement, cargoItems, reviewTicks, tool, harvests, Optional.empty());
    }
    public ForestryRules withStarterEquipment(String kind, int quantity) {
        return new ForestryRules(patches, reserveItems, resumeBelowItems, workersPerSettlement, cargoItems, reviewTicks, tool, harvests,
                Optional.of(new StarterEquipment(kind, quantity)), source, clearing, replanting);
    }
    public ForestryRules withWorkers(int people) {
        return new ForestryRules(patches, reserveItems, resumeBelowItems, people, cargoItems, reviewTicks, tool, harvests,
                starterEquipment, source, clearing, replanting);
    }
    public ForestryRules withReserve(int target, int resumeBelow) {
        return new ForestryRules(patches, target, resumeBelow, workersPerSettlement, cargoItems, reviewTicks,
                tool, harvests, starterEquipment, source, clearing, replanting);
    }
    public record Patch(String id, SubjectId knownBy, int innerRadius, int outerRadius,
                        int spacing, int densityPermille, long salt) {
        public Patch {
            Objects.requireNonNull(knownBy);
            if (id == null || !id.matches("[a-z0-9_]+:[a-z0-9_./-]+") || innerRadius < 32
                    || outerRadius <= innerRadius || outerRadius > 256 || spacing < 5 || spacing > 32
                    || densityPermille < 1 || densityPermille > 1000)
                throw new IllegalArgumentException("invalid authored forest patch");
        }
        String canonicalText() { return id + ":" + knownBy.value() + ":" + innerRadius + ":" + outerRadius
                + ":" + spacing + ":" + densityPermille + ":" + salt; }
    }
    public ForestryRules {
        Objects.requireNonNull(source); Objects.requireNonNull(clearing); Objects.requireNonNull(replanting);
        if(source==Source.NATIVE_TREES && !patches.isEmpty())throw new IllegalArgumentException("native trees cannot carry authored forest patches");
        patches = List.copyOf(patches); starterEquipment = Objects.requireNonNull(starterEquipment); Objects.requireNonNull(tool); harvests = List.copyOf(harvests);
        if (patches.size() > 32 || patches.stream().map(Patch::id).distinct().count() != patches.size()
                || reserveItems < 0 || reserveItems > 65536 || resumeBelowItems < 0 || resumeBelowItems > reserveItems
                || reserveItems > 0 && resumeBelowItems == 0
                || workersPerSettlement < 1 || workersPerSettlement > 8 || cargoItems < 1 || cargoItems > 64
                || reviewTicks < 1 || harvests.isEmpty() || harvests.size() > 32
                || harvests.stream().map(TreeHarvestProfile::id).distinct().count() != harvests.size()
                || harvests.stream().map(profile -> profile.species() + "|" + profile.logKind()).distinct().count() != harvests.size())
            throw new IllegalArgumentException("invalid bounded forestry policy");
    }
    public boolean enabled() { return source==Source.NATIVE_TREES || !patches.isEmpty(); }
    public static ForestryRules disabled() {
        return new ForestryRules(List.of(), 256, 192, 2, 64, 200,
                new ToolRequirement("pale_mirror:chop", 1, 1), initialHarvests());
    }
    public static ForestryRules graybox() {
        return new ForestryRules(List.of(
                new Patch("pale_mirror:clearwater_forest", new SubjectId("settlement:7"), 64, 144, 7, 680, 103),
                new Patch("pale_mirror:dawnbridge_forest", new SubjectId("settlement:3"), 72, 128, 9, 530, 211),
                new Patch("pale_mirror:hearthvale_forest", new SubjectId("settlement:6"), 80, 152, 8, 610, 307)),
                256, 192, 2, 64, 20, new ToolRequirement("pale_mirror:chop", 1, 1), initialHarvests());
    }
    private static List<TreeHarvestProfile> initialHarvests() {
        return List.of(new TreeHarvestProfile("pale_mirror:oak_felling_v1", "minecraft:oak", "minecraft:oak_log",
                "minecraft:blocks/oak_log", "minecraft:oak_log"));
    }
    public TreeHarvestProfile requireHarvest(String species, String logKind) {
        return harvests.stream().filter(profile -> profile.species().equals(species) && profile.logKind().equals(logKind))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("tree material has no declared harvest capability"));
    }
    public String canonicalText() {
        String declaration=source==Source.AUTHORED_PATCHES ? "" : "source:native_trees_v1|";
        return declaration + patches.stream().sorted(Comparator.comparing(Patch::id)).map(Patch::canonicalText)
                .collect(java.util.stream.Collectors.joining(";")) + "|" + reserveItems + ":" + resumeBelowItems
                + ":" + workersPerSettlement + ":" + cargoItems + ":" + reviewTicks + ":" + tool.canonicalText() + "|startup:" + starterEquipment + "|"
                + harvests.stream().sorted(Comparator.comparing(TreeHarvestProfile::id)).map(TreeHarvestProfile::canonicalText)
                    .collect(java.util.stream.Collectors.joining(";"))
                + clearing.map(value -> "|clearing:" + value.canonicalText()).orElse("")
                + replanting.map(value -> "|replanting:" + value.canonicalText()).orElse("");
    }
}
