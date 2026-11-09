package io.farfrontier.palemirror.frontier.v3.model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Immutable surveyed support datum consumed by topology and materialization compilers. */
public record TerrainSurfacePlan(int baselineSupportY, Map<TerrainColumn, Integer> surveyedSupportY,
        java.util.Optional<io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey> surveyedTerrain,
        io.farfrontier.palemirror.frontier.v3.worldgen.InitialSitePreparation preparation) {
    public TerrainSurfacePlan(int baselineSupportY, Map<TerrainColumn,Integer> surveyedSupportY) {
        this(baselineSupportY,surveyedSupportY,java.util.Optional.empty(),io.farfrontier.palemirror.frontier.v3.worldgen.InitialSitePreparation.NONE);
    }
    public TerrainSurfacePlan(int baselineSupportY,Map<TerrainColumn,Integer> surveyedSupportY,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey> surveyedTerrain) {
        this(baselineSupportY,surveyedSupportY,surveyedTerrain,io.farfrontier.palemirror.frontier.v3.worldgen.InitialSitePreparation.NONE);
    }
    public static TerrainSurfacePlan surveyed(io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey terrain) {
        return new TerrainSurfacePlan(0,Map.of(),java.util.Optional.of(terrain));
    }
    public static final int MAX_SURVEYED_COLUMNS = 4_096;

    public TerrainSurfacePlan {
        Objects.requireNonNull(surveyedTerrain,"surveyed terrain");
        Objects.requireNonNull(preparation,"initial site preparation");
        if(surveyedTerrain.isEmpty() && preparation!=io.farfrontier.palemirror.frontier.v3.worldgen.InitialSitePreparation.NONE)
            throw new IllegalArgumentException("vegetation preparation requires observed native geometry");
        if(surveyedTerrain.isPresent() && (baselineSupportY!=0 || !surveyedSupportY.isEmpty()))
            throw new IllegalArgumentException("natural terrain cannot inherit synthetic height overrides");
        Objects.requireNonNull(surveyedSupportY, "surveyed support columns");
        if (surveyedSupportY.size() > MAX_SURVEYED_COLUMNS) throw new IllegalArgumentException("terrain survey column limit exceeded");
        Map<TerrainColumn, Integer> copy = new LinkedHashMap<>();
        surveyedSupportY.forEach((column, supportY) -> {
            TerrainColumn key = Objects.requireNonNull(column, "terrain survey column");
            int value = Objects.requireNonNull(supportY, "terrain support y");
            if (value == baselineSupportY) throw new IllegalArgumentException("terrain survey may not retain a baseline-equivalent column");
            if (copy.put(key, value) != null) throw new IllegalArgumentException("duplicate terrain survey column");
        });
        surveyedSupportY = Map.copyOf(copy);
    }

    public static TerrainSurfacePlan uniform(int supportY) { return new TerrainSurfacePlan(supportY, Map.of()); }

    /** Genesis explicitly supplies its hashed permission; source observations grant none by themselves. */
    public TerrainSurfacePlan withPreparation(io.farfrontier.palemirror.frontier.v3.worldgen.InitialSitePreparation policy) {
        if(preparation!=io.farfrontier.palemirror.frontier.v3.worldgen.InitialSitePreparation.NONE && preparation!=policy)
            throw new IllegalArgumentException("terrain carries a different site preparation policy");
        return preparation==policy?this:new TerrainSurfacePlan(baselineSupportY,surveyedSupportY,surveyedTerrain,policy);
    }

    public java.util.OptionalInt knownSupportYAt(int x,int z) {
        return surveyedTerrain.map(terrain->terrain.groundAt(x,z))
                .orElseGet(()->java.util.OptionalInt.of(surveyedSupportY.getOrDefault(new TerrainColumn(x,z),baselineSupportY)));
    }
    public int supportYAt(int x, int z) {
        return knownSupportYAt(x,z).orElseThrow(()->new IllegalArgumentException("terrain support is unknown at "+x+","+z));
    }

    public TerrainSurfacePlan withSurveyedSupport(int x, int z, int supportY) {
        if(surveyedTerrain.isPresent())throw new IllegalStateException("height overrides cannot alter observed three-dimensional terrain");
        Map<TerrainColumn, Integer> next = new LinkedHashMap<>(surveyedSupportY);
        TerrainColumn column = new TerrainColumn(x, z);
        if (supportY == baselineSupportY) next.remove(column); else next.put(column, supportY);
        return new TerrainSurfacePlan(baselineSupportY, next);
    }

    /** Stable canonical text independent of map insertion order. */
    public String canonicalText() {
        if(surveyedTerrain.isPresent())return "surveyed="+surveyedTerrain.orElseThrow().canonicalText()+"|preparation="+preparation.canonicalText();
        StringBuilder text = new StringBuilder("base=").append(baselineSupportY);
        surveyedSupportY.entrySet().stream().sorted(Map.Entry.comparingByKey(java.util.Comparator
                .comparingInt((TerrainColumn column) -> column.x()).thenComparingInt(TerrainColumn::z)))
                .forEach(entry -> text.append('|').append(entry.getKey().x()).append(',').append(entry.getKey().z())
                        .append('=').append(entry.getValue()));
        return text.toString();
    }
}
