package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.util.*;

/** A compact first pass over the immutable survey, followed by exact alternatives when needed. */
public final class NativeMineralProspects {
    public record Prospect(SubjectId area, BlockExtraction.Definition material, BlockPosition source, long cost) { }
    private record Bin(String material, int x, int z) { }
    private static final ImmutableResultView<SubjectId,List<Prospect>> INDEX = new ImmutableResultView<>(64);
    private NativeMineralProspects() { }
    public static List<Prospect> read(FrontierWorldState state, SubjectId home) {
        return read(state.bootstrap(), state.siteUses(), home);
    }
    public static List<Prospect> read(FrontierBootstrap bootstrap, SiteUseState rights, SubjectId home) {
        return INDEX.get(List.of(bootstrap, rights.areas()), home, () -> build(bootstrap, rights, home));
    }
    private static List<Prospect> build(FrontierBootstrap bootstrap, SiteUseState rights, SubjectId home) {
        var survey = alternatives(bootstrap, rights, home, bootstrap.ruleset().goodsTrade().supplyPlanning().commodities().keySet());
        var bins=new HashMap<Bin,Prospect>();
        while (survey.hasNext()) {
            for (var prospect : survey.next()) {
                var position = prospect.source();
                var bin = new Bin(prospect.material().id(), Math.floorDiv(position.x(), 4), Math.floorDiv(position.z(), 4));
                bins.merge(bin, prospect, (first, second) -> ORDER.compare(first, second) <= 0 ? first : second);
            }
        }
        // Retain geographic alternatives before extra candidates in the same parcel. Live buildings,
        // fields and depletion are checked at admission; they cannot force a global survey re-index.
        record AreaMaterial(SubjectId area,String material) { }
        record Ranked(int rank,Prospect prospect) { }
        var byArea=new HashMap<AreaMaterial,List<Prospect>>();
        for(var value:bins.values())byArea.computeIfAbsent(new AreaMaterial(value.area(),value.material().id()),ignored->new ArrayList<>()).add(value);
        var ranked=new ArrayList<Ranked>();
        for(var group:byArea.values()) { group.sort(ORDER);for(int i=0;i<group.size();i++)ranked.add(new Ranked(i,group.get(i))); }
        var counts=new HashMap<String,Integer>();
        int limit = bootstrap.ruleset().extraction().nativeSources().orElseThrow().maximumProspectsPerMaterial();
        var retained=ranked.stream().sorted(Comparator.comparingInt(Ranked::rank).thenComparing(Ranked::prospect,ORDER)).map(Ranked::prospect)
                .filter(value->counts.merge(value.material().id(),1,Integer::sum)<=limit).toList();
        return retained.stream().sorted(ORDER).toList();
    }

    /** One survey tile per step. The caller retains its approach cursor and can yield between tiles. */
    public static Iterator<List<Prospect>> alternatives(FrontierBootstrap bootstrap, SiteUseState rights, SubjectId home,
            Set<String> wantedOutputs) {
        var policy = bootstrap.ruleset().extraction().nativeSources().orElseThrow();
        var materials = new HashMap<BlockExtraction.Block, BlockExtraction.Definition>();
        var marketProducts = bootstrap.ruleset().goodsTrade().supplyPlanning().commodities().keySet();
        for (var material : policy.materials()) {
            if (material.coldOutput().stream().anyMatch(output -> marketProducts.contains(output.itemKind()) && wantedOutputs.contains(output.itemKind())))
                materials.put(material.before(), material);
        }
        if (materials.isEmpty()) return Collections.emptyIterator();
        var survey = bootstrap.terrain().surveyedTerrain().orElseThrow().data();
        var byPalette = new BlockExtraction.Definition[survey.palette().size()];
        for (int index = 0; index < byPalette.length; index++) {
            var block = survey.palette().get(index).observedState().orElseThrow();
            byPalette[index] = materials.get(new BlockExtraction.Block(block.kind(), block.properties()));
        }
        var center = bootstrap.settlements().stream().filter(value -> value.id().equals(home)).findFirst().orElseThrow().anchor();
        int radius = policy.prospectRadius();
        var areas = rights.areas().values().stream().filter(area -> area.kind() == SiteUseState.Kind.EXTRACTION && area.knownBy().contains(home))
                .sorted(Comparator.comparing(SiteUseState.Area::id)).toList();
        return survey.tiles().keySet().stream().filter(region -> intersects(region, center.x() - radius, center.z() - radius, center.x() + radius, center.z() + radius))
                .sorted(Comparator.comparingLong((Region region) -> Math.abs(region.x() * 16L + 8 - center.x()) + Math.abs(region.z() * 16L + 8 - center.z()))
                        .thenComparingInt(Region::x).thenComparingInt(Region::z))
                .map(region -> scan(survey.tiles().get(region), region, areas, center, radius, policy.maximumInitialDepth(), byPalette)).iterator();
    }

    public static boolean hasRequestedMineral(FrontierBootstrap bootstrap, SurveyedTerrain survey, Set<String> wanted) {
        var policy = bootstrap.ruleset().extraction().nativeSources().orElseThrow();
        var materials = new HashMap<BlockExtraction.Block, BlockExtraction.Definition>();
        policy.materials().stream().filter(material -> material.coldOutput().stream().anyMatch(output -> wanted.contains(output.itemKind())))
                .forEach(material -> materials.put(material.before(), material));
        if (materials.isEmpty()) return false;
        var entry = survey.tiles().entrySet().iterator().next();
        var region = entry.getKey();
        int x = region.x() * 16, z = region.z() * 16;
        var min = new BlockPosition(x, survey.minY(), z);
        var area = new SiteUseState.Area(new SubjectId("natural:survey-tile"), SiteUseState.Kind.EXTRACTION,
                new io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume(min,
                        new BlockPosition(x + 15, survey.maxY() - 1, z + 15)), Set.of());
        return !scan(entry.getValue(), region, List.of(area), min, 16, policy.maximumInitialDepth(),
                palette(survey, materials)).isEmpty();
    }
    private static BlockExtraction.Definition[] palette(SurveyedTerrain survey, Map<BlockExtraction.Block, BlockExtraction.Definition> materials) {
        return survey.palette().stream().map(cell -> cell.observedState()
                .map(block -> materials.get(new BlockExtraction.Block(block.kind(), block.properties()))).orElse(null))
                .toArray(BlockExtraction.Definition[]::new);
    }
    public static Iterator<List<Prospect>> supplemented(FrontierBootstrap bootstrap, SiteUseState rights, SubjectId home,
            Set<String> wantedOutputs, Map<Region, SurveyedTerrain> surveys) {
        var policy = bootstrap.ruleset().extraction().nativeSources().orElseThrow();
        var centre = FrontierWorldStateSupport.settlement(bootstrap, home).anchor();
        var areas = rights.areas().values().stream().filter(area -> area.kind() == SiteUseState.Kind.EXTRACTION
                && rights.available(area.id(), area.kind(), home)).toList();
        var materials = new HashMap<BlockExtraction.Block, BlockExtraction.Definition>();
        policy.materials().stream().filter(material -> material.coldOutput().stream().anyMatch(output -> wantedOutputs.contains(output.itemKind())))
                .forEach(material -> materials.put(material.before(), material));
        return surveys.entrySet().stream().filter(entry -> areas.stream().anyMatch(area -> intersects(entry.getKey(),
                    area.extent().min().x(), area.extent().min().z(), area.extent().max().x(), area.extent().max().z())))
                .sorted(Comparator.comparingLong((Map.Entry<Region, SurveyedTerrain> entry) ->
                        Math.abs(entry.getKey().x() * 16L + 8 - centre.x()) + Math.abs(entry.getKey().z() * 16L + 8 - centre.z()))
                        .thenComparingInt(entry -> entry.getKey().x()).thenComparingInt(entry -> entry.getKey().z()))
                .map(entry -> {
                    var data = entry.getValue();
                    return scan(data.tiles().get(entry.getKey()), entry.getKey(), areas, centre, Integer.MAX_VALUE,
                            policy.maximumInitialDepth(), palette(data, materials));
                }).iterator();
    }
    private static boolean intersects(Region region, int minX, int minZ, int maxX, int maxZ) {
        int x = region.x() * 16, z = region.z() * 16;
        return x <= maxX && z <= maxZ && x + 15 >= minX && z + 15 >= minZ;
    }

    private static List<Prospect> scan(SurveyedTerrain.Tile tile, Region region, List<SiteUseState.Area> areas, BlockPosition center,
            int radius, int maximumDepth, BlockExtraction.Definition[] materials) {
        int tx = region.x() * 16, tz = region.z() * 16;
        var tileAreas = areas.stream().filter(area -> intersects(region, area.extent().min().x(), area.extent().min().z(),
                area.extent().max().x(), area.extent().max().z())).toList();
        if (tileAreas.isEmpty()) return List.of();
        var starts = tile.starts(); var ends = tile.ends(); var cells = tile.cells(); var ground = tile.ground();
        var result = new ArrayList<Prospect>();
        for (int column = 0; column < SurveyedTerrain.COLUMNS_PER_TILE; column++) {
            int x = tx + column / 16, z = tz + column % 16;
            if (ground[column] == SurveyedTerrain.NO_GROUND || Math.abs((long) x - center.x()) > radius || Math.abs((long) z - center.z()) > radius) continue;
            for (int run = starts[column]; run < starts[column + 1]; run++) {
                var material = cells[run] < 0 ? null : materials[cells[run]];
                if (material == null) continue;
                int top = ends[run] - 1;
                int bottom = material.before().kind().endsWith("_ore")
                        ? Math.max(run == starts[column] ? tile.minY() : ends[run - 1], ground[column] - maximumDepth)
                        : top;
                // Every known ore block remains independently discoverable after
                // the higher face is depleted. Terrain runs compress storage,
                // not the recoverable resource volume.
                for (int y = Math.min(top, ground[column]); y >= bottom; y--) {
                    int depth = ground[column] - y;
                    if (depth > maximumDepth) continue;
                    var source = new BlockPosition(x, y, z);
                    for (var area : tileAreas) if (area.extent().contains(source)) {
                        long cost = depth * 16L + Math.abs((long) x - center.x()) + Math.abs((long) z - center.z());
                        result.add(new Prospect(area.id(), material, source, cost));
                        break;
                    }
                }
            }
        }
        result.sort(ORDER);
        return result;
    }
    private static final Comparator<Prospect> ORDER=Comparator.comparingLong(Prospect::cost).thenComparing(value->value.material().id())
            .thenComparingInt(value->value.source().x()).thenComparingInt(value->value.source().z()).thenComparingInt(value->value.source().y());
}
