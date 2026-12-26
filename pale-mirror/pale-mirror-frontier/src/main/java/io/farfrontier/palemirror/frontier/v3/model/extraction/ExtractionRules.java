package io.farfrontier.palemirror.frontier.v3.model.extraction;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Persisted content policy. The work/transport algorithms do not select a commodity. */
public record ExtractionRules(boolean enabled, int producerStride, int width, int depth,
                              int reserveItems, int minersPerSite, int haulBatch,
                              long reviewTicks, int exteriorClearance, int pitDepth, int projectionWritesPerTurn, BlockExtraction.Definition source,
                              int developmentBatchCells,
                              java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockStratum> geology,
                              java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.ExcavationTerraces> terraces,
                              java.util.Optional<ExtractionSurfaceCut> surfaceCut,
                              java.util.Optional<ExtractionRockRise> rockRise,
                              java.util.Optional<ExtractionPocketProfile> pocket,
                              List<ExtractionPocketProfile> additionalPockets,
                              java.util.Optional<NativeMineralRules> nativeSources) {
    public ExtractionRules(boolean enabled, int producerStride, int width, int depth, int reserveItems,
            int minersPerSite, int haulBatch, long reviewTicks, int exteriorClearance, int pitDepth,
            int projectionWritesPerTurn, BlockExtraction.Definition source, int developmentBatchCells,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockStratum> geology,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.ExcavationTerraces> terraces,
            java.util.Optional<ExtractionSurfaceCut> surfaceCut, java.util.Optional<ExtractionRockRise> rockRise,
            java.util.Optional<ExtractionPocketProfile> pocket, List<ExtractionPocketProfile> additionalPockets) {
        this(enabled, producerStride, width, depth, reserveItems, minersPerSite, haulBatch, reviewTicks,
                exteriorClearance, pitDepth, projectionWritesPerTurn, source, developmentBatchCells,
                geology, terraces, surfaceCut, rockRise, pocket, additionalPockets, java.util.Optional.empty());
    }
    public ExtractionRules(boolean enabled, int producerStride, int width, int depth, int reserveItems,
            int minersPerSite, int haulBatch, long reviewTicks, int exteriorClearance, int pitDepth,
            int projectionWritesPerTurn, BlockExtraction.Definition source, int developmentBatchCells,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockStratum> geology,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.ExcavationTerraces> terraces,
            java.util.Optional<ExtractionSurfaceCut> surfaceCut, java.util.Optional<ExtractionRockRise> rockRise,
            java.util.Optional<ExtractionPocketProfile> pocket) {
        this(enabled, producerStride, width, depth, reserveItems, minersPerSite, haulBatch, reviewTicks, exteriorClearance,
                pitDepth, projectionWritesPerTurn, source, developmentBatchCells, geology, terraces, surfaceCut, rockRise, pocket, List.of());
    }
    public ExtractionRules(boolean enabled, int producerStride, int width, int depth, int reserveItems,
            int minersPerSite, int haulBatch, long reviewTicks, int exteriorClearance, int pitDepth,
            int projectionWritesPerTurn, BlockExtraction.Definition source, int developmentBatchCells,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockStratum> geology,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.ExcavationTerraces> terraces,
            java.util.Optional<ExtractionSurfaceCut> surfaceCut, java.util.Optional<ExtractionRockRise> rockRise) {
        this(enabled, producerStride, width, depth, reserveItems, minersPerSite, haulBatch, reviewTicks,
                exteriorClearance, pitDepth, projectionWritesPerTurn, source, developmentBatchCells, geology,
                terraces, surfaceCut, rockRise, java.util.Optional.empty());
    }
    public ExtractionRules(boolean enabled, int producerStride, int width, int depth, int reserveItems,
            int minersPerSite, int haulBatch, long reviewTicks, int exteriorClearance, int pitDepth,
            int projectionWritesPerTurn, BlockExtraction.Definition source, int developmentBatchCells,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockStratum> geology,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.ExcavationTerraces> terraces,
            java.util.Optional<ExtractionSurfaceCut> surfaceCut) {
        this(enabled, producerStride, width, depth, reserveItems, minersPerSite, haulBatch, reviewTicks,
                exteriorClearance, pitDepth, projectionWritesPerTurn, source, developmentBatchCells, geology, terraces, surfaceCut,
                java.util.Optional.empty());
    }
    public ExtractionRules(boolean enabled, int producerStride, int width, int depth, int reserveItems,
            int minersPerSite, int haulBatch, long reviewTicks, int exteriorClearance, int pitDepth,
            int projectionWritesPerTurn, BlockExtraction.Definition source, int developmentBatchCells,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockStratum> geology,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.ExcavationTerraces> terraces) {
        this(enabled, producerStride, width, depth, reserveItems, minersPerSite, haulBatch, reviewTicks,
                exteriorClearance, pitDepth, projectionWritesPerTurn, source, developmentBatchCells, geology, terraces, java.util.Optional.empty());
    }
    public ExtractionRules(boolean enabled, int producerStride, int width, int depth, int reserveItems,
            int minersPerSite, int haulBatch, long reviewTicks, int exteriorClearance, int pitDepth,
            int projectionWritesPerTurn, BlockExtraction.Definition source, int developmentBatchCells,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockStratum> geology) {
        this(enabled, producerStride, width, depth, reserveItems, minersPerSite, haulBatch, reviewTicks,
                exteriorClearance, pitDepth, projectionWritesPerTurn, source, developmentBatchCells, geology, java.util.Optional.empty());
    }
    public ExtractionRules(boolean enabled, int producerStride, int width, int depth, int reserveItems,
            int minersPerSite, int haulBatch, long reviewTicks, int exteriorClearance, int pitDepth,
            int projectionWritesPerTurn, BlockExtraction.Definition source, int developmentBatchCells) {
        this(enabled, producerStride, width, depth, reserveItems, minersPerSite, haulBatch, reviewTicks,
                exteriorClearance, pitDepth, projectionWritesPerTurn, source, developmentBatchCells, java.util.Optional.empty());
    }
    public ExtractionRules(boolean enabled, int producerStride, int width, int depth, int reserveItems,
            int minersPerSite, int haulBatch, long reviewTicks, int exteriorClearance, int pitDepth,
            int projectionWritesPerTurn, BlockExtraction.Definition source) {
        this(enabled, producerStride, width, depth, reserveItems, minersPerSite, haulBatch, reviewTicks,
                exteriorClearance, pitDepth, projectionWritesPerTurn, source, 0);
    }
    public ExtractionRules {
        Objects.requireNonNull(nativeSources);
        if (nativeSources.isPresent() && (!enabled || geology.isPresent() || terraces.isPresent()
                || surfaceCut.isPresent() || rockRise.isPresent() || pocket.isPresent() || !additionalPockets.isEmpty()
                || !nativeSources.orElseThrow().materials().contains(source)))
            throw new IllegalArgumentException("native survey source cannot inherit invented geological geometry");
        Objects.requireNonNull(source); Objects.requireNonNull(geology); Objects.requireNonNull(terraces); Objects.requireNonNull(surfaceCut);
        Objects.requireNonNull(rockRise); Objects.requireNonNull(pocket);
        additionalPockets = List.copyOf(additionalPockets);
        if (additionalPockets.size() > 3) throw new IllegalArgumentException("too many graybox mining installations per producer");
        java.util.stream.Stream.concat(pocket.stream(), additionalPockets.stream()).forEach(value -> {
            if (!enabled || value.material().before().equals(source.before())
                    || (value.firstDepth() + value.depthCells() > depth || value.firstRow() + value.rowCells() > width)
                        && (geology.isEmpty() || terraces.isEmpty()))
                throw new IllegalArgumentException("deposit inclusion has no finite compatible geological development");
        });
        if (rockRise.isPresent() && (!enabled || surfaceCut.isEmpty() || geology.isEmpty()))
            throw new IllegalArgumentException("rock rise requires an explicit contiguous terrain baseline");
        if (producerStride < 1 || producerStride > 12 || width < 2 || width > 32
                || depth < 1 || depth > 32 || reserveItems < 1 || reserveItems > 3_456
                || minersPerSite < 1 || minersPerSite > 8 || haulBatch < 1 || haulBatch > 64
                || reviewTicks < 1 || reviewTicks > 24_000 || exteriorClearance < 4 || exteriorClearance > 64
                || pitDepth < 1 || pitDepth > 8 || projectionWritesPerTurn < 1 || projectionWritesPerTurn > 256
                || developmentBatchCells < 0 || developmentBatchCells > 256
                || terraces.isPresent() && (geology.isEmpty() || developmentBatchCells < 2))
            throw new IllegalArgumentException("invalid bounded extraction content rules");
        if (surfaceCut.isPresent() && (terraces.isEmpty() || geology.isEmpty()
                || surfaceCut.orElseThrow().topY() != geology.orElseThrow().maxY() + 1
                || surfaceCut.orElseThrow().cover().before().equals(source.before())))
            throw new IllegalArgumentException("surface cut requires contiguous declared geology");
    }
    public static ExtractionRules disabled() { return initial(false); }
    public static ExtractionRules graybox() { return initial(true); }
    public static ExtractionRules expandingGraybox() {
        var base = graybox();
        return new ExtractionRules(true, base.producerStride(), base.width(), 32, base.reserveItems(),
                base.minersPerSite(), base.haulBatch(), base.reviewTicks(), base.exteriorClearance(),
                base.pitDepth(), base.projectionWritesPerTurn(), base.source(), 16);
    }
    public static ExtractionRules developingGraybox() {
        var base = expandingGraybox();
        // Matches the independent graybox datapack: bedrock -64, stone -63..62, cap63.
        return new ExtractionRules(base.enabled(), base.producerStride(), base.width(), base.depth(), base.reserveItems(),
                base.minersPerSite(), base.haulBatch(), base.reviewTicks(), base.exteriorClearance(), base.pitDepth(),
                base.projectionWritesPerTurn(), base.source(), base.developmentBatchCells(), java.util.Optional.of(
                        new io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockStratum(-63, 62, "minecraft:stone", 1)));
    }
    public static ExtractionRules terracedGraybox() {
        var base = developingGraybox();
        // A modest real initial face makes later development visible before the first reserves fill.
        return new ExtractionRules(base.enabled(), base.producerStride(), base.width(), 4, base.reserveItems(),
                base.minersPerSite(), base.haulBatch(), base.reviewTicks(), base.exteriorClearance(), base.pitDepth(),
                base.projectionWritesPerTurn(), base.source(), base.developmentBatchCells(), base.geology(),
                java.util.Optional.of(new io.farfrontier.palemirror.frontier.v3.model.geometry.ExcavationTerraces(4, 4)),
                java.util.Optional.of(new ExtractionSurfaceCut(63, 1, new BlockExtraction.Definition(
                        "pale_mirror:quarry_surface_preparation", new BlockExtraction.Block("minecraft:grass_block", Map.of("snowy", "false")),
                        new BlockExtraction.Block("minecraft:air", Map.of()),
                        new io.farfrontier.palemirror.frontier.v3.model.tooling.ToolRequirement(
                                io.farfrontier.palemirror.frontier.v3.model.tooling.ToolAbilities.DIG, 0, 1), "minecraft:blocks/grass_block",
                        List.of(new BlockExtraction.Output("minecraft:dirt", 1))))));
    }
    private static ExtractionRules initial(boolean enabled) {
        return new ExtractionRules(enabled, 2, 8, 16, 64, 2, 64, 200, 8, 3, 64,
                new BlockExtraction.Definition("pale_mirror:stone_extraction",
                        new BlockExtraction.Block("minecraft:stone", Map.of()),
                        new BlockExtraction.Block("minecraft:air", Map.of()),
                        new io.farfrontier.palemirror.frontier.v3.model.tooling.ToolRequirement(
                                io.farfrontier.palemirror.frontier.v3.model.tooling.ToolAbilities.MINE, 0, 1), "minecraft:blocks/stone",
                        List.of(new BlockExtraction.Output("minecraft:cobblestone", 1))));
    }
    public static ExtractionRules availableFrontGraybox() {
        var base = terracedGraybox();
        return new ExtractionRules(base.enabled(), base.producerStride(), base.width(), base.depth(), base.reserveItems(),
                base.minersPerSite(), base.haulBatch(), base.reviewTicks(), base.exteriorClearance(), base.pitDepth(),
                base.projectionWritesPerTurn(), base.source(), base.developmentBatchCells(), base.geology(), base.terraces(),
                base.surfaceCut(), java.util.Optional.of(new ExtractionRockRise(6, 4, 2)));
    }
    public ExtractionRules withReserveItems(int quantity) {
        return new ExtractionRules(enabled, producerStride, width, depth, quantity, minersPerSite, haulBatch,
                reviewTicks, exteriorClearance, pitDepth, projectionWritesPerTurn, source, developmentBatchCells,
                geology, terraces, surfaceCut, rockRise, pocket, additionalPockets, nativeSources);
    }
    public ExtractionRules withMiners(int people) {
        return new ExtractionRules(enabled, producerStride, width, depth, reserveItems, people, haulBatch,
                reviewTicks, exteriorClearance, pitDepth, projectionWritesPerTurn, source, developmentBatchCells,
                geology, terraces, surfaceCut, rockRise, pocket, additionalPockets, nativeSources);
    }
    public ExtractionRules withPocket(ExtractionPocketProfile value) {
        return new ExtractionRules(enabled, producerStride, width, depth, reserveItems, minersPerSite, haulBatch,
                reviewTicks, exteriorClearance, pitDepth, projectionWritesPerTurn, source, developmentBatchCells,
                geology, terraces, surfaceCut, rockRise, java.util.Optional.of(value), additionalPockets, nativeSources);
    }
    public ExtractionRules withAdditionalPockets(List<ExtractionPocketProfile> values) {
        return new ExtractionRules(enabled, producerStride, width, depth, reserveItems, minersPerSite, haulBatch,
                reviewTicks, exteriorClearance, pitDepth, projectionWritesPerTurn, source, developmentBatchCells,
                geology, terraces, surfaceCut, rockRise, pocket, values, nativeSources);
    }
    public ExtractionRules withNativeSources(NativeMineralRules policy) {
        return new ExtractionRules(enabled, producerStride, width, depth, reserveItems, minersPerSite, haulBatch,
                reviewTicks, exteriorClearance, pitDepth, projectionWritesPerTurn, source, developmentBatchCells,
                geology, terraces, surfaceCut, rockRise, pocket, additionalPockets, java.util.Optional.of(policy));
    }
    /** Fresh-world content placement only; runtime work consumes persisted site and geology declarations. */
    public ExtractionRules installation(int index) {
        if (nativeSources.isPresent()) throw new IllegalArgumentException("native sources have no authored quarry installation");
        if (index < 0 || index > additionalPockets.size()) throw new IllegalArgumentException("unknown mining installation profile");
        return new ExtractionRules(enabled, producerStride, width, depth, reserveItems, minersPerSite, haulBatch,
                reviewTicks, exteriorClearance, pitDepth, projectionWritesPerTurn, source, developmentBatchCells,
                geology, terraces, surfaceCut, rockRise, index == 0 ? pocket : java.util.Optional.of(additionalPockets.get(index - 1)));
    }
    public String canonicalText() {
        return enabled + "|" + producerStride + "|" + width + "|" + depth + "|" + reserveItems
                + "|" + minersPerSite + "|" + haulBatch + "|" + reviewTicks
                + "|" + exteriorClearance + "|" + pitDepth + "|" + projectionWritesPerTurn + "|" + source.id()
                + "|" + blockText(source.before()) + "|" + blockText(source.after())
                + "|" + source.toolRequirement() + "|" + source.lootTable() + "|" + source.outputPolicy() + "|"
                + source.coldOutput().stream().map(value -> value.itemKind() + ":" + value.quantity())
                    .collect(java.util.stream.Collectors.joining(";"))
                + (developmentBatchCells == 0 ? "" : "|development=" + developmentBatchCells)
                + geology.map(value -> "|geology=" + value.canonicalText()).orElse("")
                + terraces.map(value -> "|terraces=" + value.canonicalText()).orElse("")
                + surfaceCut.map(value -> "|surface-cut=" + value.canonicalText()).orElse("")
                + rockRise.map(value -> "|rock-rise=" + value.canonicalText()).orElse("")
                + pocket.map(value -> "|pocket=" + value.canonicalText()).orElse("")
                + (additionalPockets.isEmpty() ? "" : "|additional-pockets=" + additionalPockets.stream()
                        .map(ExtractionPocketProfile::canonicalText).collect(java.util.stream.Collectors.joining(";")))
                + nativeSources.map(value -> "|native-survey=" + value.canonicalText()).orElse("");
    }
    public java.util.Optional<BlockExtraction.Definition> definitionFor(BlockExtraction.Block block) {
        return definitions().stream().filter(definition -> definition.before().equals(block)).findFirst();
    }
    public List<BlockExtraction.Definition> definitions() {
        var values = new java.util.LinkedHashMap<BlockExtraction.Block, BlockExtraction.Definition>();
        var declarations = new java.util.ArrayList<BlockExtraction.Definition>(); declarations.add(source);
        surfaceCut.ifPresent(value -> declarations.add(value.cover())); pocket.ifPresent(value -> declarations.add(value.material()));
        additionalPockets.forEach(value -> declarations.add(value.material()));
        nativeSources.ifPresent(value -> declarations.addAll(value.materials()));
        var ids = new java.util.HashMap<String, BlockExtraction.Definition>();
        for (var definition : declarations) {
            var prior = values.putIfAbsent(definition.before(), definition); var named = ids.putIfAbsent(definition.id(), definition);
            if (prior != null && !prior.equals(definition) || named != null && !named.equals(definition))
                throw new IllegalArgumentException("conflicting extraction material definitions");
        }
        return List.copyOf(values.values());
    }
    static String blockText(BlockExtraction.Block block) {
        return block.kind() + block.properties().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> ";" + entry.getKey() + "=" + entry.getValue())
                .collect(java.util.stream.Collectors.joining());
    }
}
