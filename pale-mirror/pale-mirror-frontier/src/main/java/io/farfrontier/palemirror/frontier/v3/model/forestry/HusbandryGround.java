package io.farfrontier.palemirror.frontier.v3.model.forestry;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.agriculture.ArableGround;
import io.farfrontier.palemirror.frontier.v3.model.agriculture.CultivationRules;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.LandPlots;
import io.farfrontier.palemirror.frontier.v3.model.land.SettlementTerritory;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey;
import java.util.*;

/** Where each town keeps its grove and its fields. Derived once from the founding survey and the building plots, like the
 * town border, and never stored. Empty without the grove rule.
 * Field land is a preference, not a border: its trees are felled first and not set again, so that the fields find open
 * soil by the farm. Fields still spread wherever the land suits them. */
public final class HusbandryGround {
    /** One lattice plot: every tree place in it is in reach of the one station in its middle. */
    public record Plot(SurfaceAnchor station, List<BlockPosition> places) {
        public Plot { Objects.requireNonNull(station); places = List.copyOf(places); }
    }
    private record Tile(int x, int z) { }
    private record Candidate(Tile tile, Plot plot, long cost) { }
    private static final Set<String> SOIL = Set.of("minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:rooted_dirt",
            "minecraft:podzol", "minecraft:mycelium", "minecraft:moss_block");
    private static final Set<String> AIR = Set.of("minecraft:air", "minecraft:cave_air");
    private static final HusbandryGround NONE = new HusbandryGround();
    private record View(java.lang.ref.WeakReference<FrontierBootstrap> world, HusbandryGround ground) { }
    private static volatile List<View> views = List.of();

    private final List<SettlementTerritory> towns;
    private final Map<SubjectId, List<Plot>> plots = new HashMap<>();
    private final Set<Tile> tiles = new HashSet<>();
    private final Set<Tile> fields = new HashSet<>();
    private final int pitch;
    /** Reach of an ordinary crown from its trunk; less than half a lattice step, so four corners find every plot. */
    private static final int CROWN = 4;
    /** Field land is kept with room to spare, because fields and passages never fill a plot. */
    private static final int FIELD_MARGIN_PERMILLE = 1_500;

    public static HusbandryGround of(FrontierBootstrap bootstrap) {
        return bootstrap.ruleset().forestry().replanting().flatMap(ForestryRules.Replanting::grove).isEmpty()
                || bootstrap.ruleset().labour().commonWork().isEmpty() ? NONE : view(bootstrap);
    }
    /** Every planning thread reads the same few worlds, so they share one derived view of each. */
    private static HusbandryGround view(FrontierBootstrap bootstrap) {
        for (var view : views) if (view.world().refersTo(bootstrap)) return view.ground();
        synchronized (HusbandryGround.class) {
            for (var view : views) if (view.world().refersTo(bootstrap)) return view.ground();
            var ground = new HusbandryGround(bootstrap); var next = new ArrayList<View>();
            next.add(new View(new java.lang.ref.WeakReference<>(bootstrap), ground));
            views.stream().filter(view -> !view.world().refersTo(null)).limit(3).forEach(next::add);
            views = List.copyOf(next);
            return ground;
        }
    }
    public static HusbandryGround none() { return NONE; }
    public List<Plot> plots(SubjectId home) { return plots.getOrDefault(home, List.of()); }
    /** Ground kept for some grove. */
    public boolean contains(int x, int z) { return !tiles.isEmpty() && tiles.contains(new Tile(Math.floorDiv(x, pitch), Math.floorDiv(z, pitch))); }
    /** A sapling is not set between the houses: what falls there is carried to the grove. */
    public boolean town(BlockPosition root) { return towns.stream().anyMatch(town -> town.contains(root.x(), root.z())); }

    /** Whether crops, not trees, are wanted on this column. */
    public boolean field(int x, int z) { return !fields.isEmpty() && fields.contains(new Tile(Math.floorDiv(x, pitch), Math.floorDiv(z, pitch))); }
    /** Whether a tree rooted here would hang over field land. */
    public boolean shadesField(BlockPosition root) {
        return field(root.x() - CROWN, root.z() - CROWN) || field(root.x() - CROWN, root.z() + CROWN)
                || field(root.x() + CROWN, root.z() - CROWN) || field(root.x() + CROWN, root.z() + CROWN);
    }
    /** Ground where a felled tree gets no successor. */
    public boolean unplanted(BlockPosition root) { return town(root) || shadesField(root); }

    private HusbandryGround() { towns = List.of(); pitch = 1; }
    private HusbandryGround(FrontierBootstrap bootstrap) {
        var work = bootstrap.ruleset().labour().commonWork().orElseThrow();
        var rules = bootstrap.ruleset().forestry().replanting().flatMap(ForestryRules.Replanting::grove).orElseThrow();
        pitch = work.plots().side() + work.plots().passage();
        towns = bootstrap.settlements().stream().map(home -> SettlementTerritory.of(home, work.townMargin())).toList();
        var survey = bootstrap.terrain().surveyedTerrain().orElse(null);
        if (survey == null) return;
        var kept = new HashSet<BlockPosition>(); var yards = new ArrayList<SettlementTerritory>(); var farms = new ArrayList<BlockPosition>();
        for (var home : bootstrap.settlements()) {
            home.layout().paving().forEach(cell -> kept.add(new BlockPosition(cell.x(), 0, cell.z())));
            home.structures().stream().filter(building -> building.kind() == StructureKind.FARM).forEach(farm -> {
                yards.add(SettlementTerritory.around(List.of(farm.placement().volume(farm.definition().parcel())), pitch)); farms.add(farm.anchor());
            });
        }
        for (var home : bootstrap.settlements().stream().sorted(Comparator.comparing(Settlement::id)).toList()) {
            var centre = home.anchor(); var found = new ArrayList<Candidate>();
            for (int x = Math.floorDiv(centre.x() - rules.reach(), pitch); x <= Math.floorDiv(centre.x() + rules.reach(), pitch); x++)
                for (int z = Math.floorDiv(centre.z() - rules.reach(), pitch); z <= Math.floorDiv(centre.z() + rules.reach(), pitch); z++) {
                    var tile = new Tile(x, z);
                    if (tiles.contains(tile) || corners(tile).anyMatch(point -> town(point) || yards.stream().anyMatch(yard -> yard.contains(point.x(), point.z())))) continue;
                    var plot = survey(survey, work.plots(), tile, rules.trunk() + rules.spread() + 1, kept).orElse(null);
                    if (plot == null) continue;
                    long near = distance(plot, centre);
                    long farm = farms.stream().mapToLong(point -> distance(plot, point)).min().orElse(Long.MAX_VALUE);
                    // Ground by a farm is worth a detour, never the whole grove.
                    found.add(new Candidate(tile, plot, near + 2 * Math.max(0, rules.farmClearance() - farm)));
                }
            var chosen = district(found, rules.plots());
            chosen.forEach(candidate -> tiles.add(candidate.tile()));
            plots.put(home.id(), chosen.stream().map(Candidate::plot).toList());
        }
        var cultivation = bootstrap.ruleset().fields().cultivation().filter(CultivationRules::openSky);
        if (cultivation.isPresent()) for (var home : bootstrap.settlements().stream().sorted(Comparator.comparing(Settlement::id)).toList())
            home.structures().stream().filter(building -> building.kind() == StructureKind.FARM)
                    .forEach(farm -> keepFields(bootstrap, home, farm, cultivation.orElseThrow().searchRadius(), kept));
    }
    /** The plots nearest to the farm, wooded or not, that together feed the founders. */
    private void keepFields(FrontierBootstrap bootstrap, Settlement home, SettlementStructure farm, int reach, Set<BlockPosition> kept) {
        record Field(Tile tile, int cells, long walk) { }
        var work = bootstrap.ruleset().labour().commonWork().orElseThrow(); var rainfed = bootstrap.ruleset().fields().rainfed();
        var survey = bootstrap.terrain().surveyedTerrain().orElseThrow(); int side = work.plots().side();
        var yard = SettlementTerritory.around(List.of(farm.placement().volume(farm.definition().parcel())), 1); var found = new ArrayList<Field>();
        for (int x = Math.floorDiv(farm.anchor().x() - reach, pitch); x <= Math.floorDiv(farm.anchor().x() + reach, pitch); x++)
            for (int z = Math.floorDiv(farm.anchor().z() - reach, pitch); z <= Math.floorDiv(farm.anchor().z() + reach, pitch); z++) {
                var tile = new Tile(x, z);
                if (tiles.contains(tile) || fields.contains(tile)) continue;
                var heights = new ArrayList<Integer>();
                for (int dx = 0; dx < side; dx++) for (int dz = 0; dz < side; dz++) {
                    var column = new BlockPosition(x * pitch + dx, 0, z * pitch + dz);
                    if (town(column) || yard.contains(column.x(), column.z()) || kept.contains(column)
                            || ArableGround.read(survey, column.x(), column.z(), rainfed) == ArableGround.NONE) continue;
                    heights.add(survey.groundAt(column.x(), column.z()).orElseThrow());
                }
                if (1000L * heights.size() < (long) work.plots().usablePermille() * side * side) continue;
                found.add(new Field(tile, heights.size(), Math.abs((long) x * pitch + side / 2 - farm.anchor().x()) + Math.abs((long) z * pitch + side / 2 - farm.anchor().z())
                        + work.plots().unevenWalk(heights.stream().mapToInt(Integer::intValue).toArray())));
            }
        long wanted = (long) home.residents().size() * CultivationRules.CELLS_PER_RESIDENT * FIELD_MARGIN_PERMILLE / 1000;
        for (var field : found.stream().sorted(Comparator.comparingLong(Field::walk).thenComparingInt(value -> value.tile().x()).thenComparingInt(value -> value.tile().z())).toList()) {
            if (wanted <= 0) return;
            fields.add(field.tile()); wanted -= field.cells();
        }
    }
    /** The nearest plots to one seed, so that a grove stays one place; the walk from home and across it decide the seed. */
    private static List<Candidate> district(List<Candidate> found, int wanted) {
        List<Candidate> best = List.of(); long least = Long.MAX_VALUE;
        for (var seed : found) {
            var near = found.stream().sorted(Comparator.comparingLong((Candidate value) -> spread(seed, value) * 4 + value.cost())
                    .thenComparingInt(value -> value.tile().x()).thenComparingInt(value -> value.tile().z())).limit(wanted).toList();
            long cost = near.stream().mapToLong(value -> value.cost() + spread(seed, value) * 4).sum();
            if (cost < least) { least = cost; best = near; }
        }
        return best.stream().sorted(Comparator.comparingLong(Candidate::cost).thenComparingInt(value -> value.tile().x())
                .thenComparingInt(value -> value.tile().z())).toList();
    }
    private static long spread(Candidate a, Candidate b) { return distance(a.plot(), b.plot().station().support()); }
    private static long distance(Plot plot, BlockPosition point) {
        return Math.abs((long) plot.station().x() - point.x()) + Math.abs((long) plot.station().z() - point.z());
    }
    private java.util.stream.Stream<BlockPosition> corners(Tile tile) {
        int x = tile.x() * pitch, z = tile.z() * pitch, last = pitch - 1;
        return java.util.stream.Stream.of(new BlockPosition(x, 0, z), new BlockPosition(x + last, 0, z), new BlockPosition(x, 0, z + last), new BlockPosition(x + last, 0, z + last));
    }
    /** Open, nearly level soil with one tree place in each quarter and a dry station in the middle. */
    private Optional<Plot> survey(WorldTerrainSurvey survey, LandPlots.Rules lattice, Tile tile, int height, Set<BlockPosition> kept) {
        int x = tile.x() * pitch, z = tile.z() * pitch, last = lattice.side() - 1, middle = lattice.side() / 2 - 1;
        if (last < 7) return Optional.empty();
        for (int dx = 0; dx < lattice.side(); dx++) for (int dz = 0; dz < lattice.side(); dz++)
            if (kept.contains(new BlockPosition(x + dx, 0, z + dz))) return Optional.empty();
        for (var offset : List.of(new Tile(0, 0), new Tile(1, 0), new Tile(0, 1), new Tile(1, 1))) {
            int sx = x + middle + offset.x(), sz = z + middle + offset.z(); var ground = survey.groundAt(sx, sz);
            if (ground.isEmpty()) continue;
            var station = new BlockPosition(sx, ground.getAsInt(), sz);
            if (!soil(survey, station) || !passable(survey, station.offset(0, 1, 0)) || !passable(survey, station.offset(0, 2, 0))) continue;
            var places = new ArrayList<BlockPosition>();
            for (int qx : new int[]{1, last - 1}) for (int qz : new int[]{1, last - 1})
                place(survey, station, x, z, qx, qz, height).ifPresent(places::add);
            if (places.size() == 4) return Optional.of(new Plot(new SurfaceAnchor(station), places));
        }
        return Optional.empty();
    }
    private static Optional<BlockPosition> place(WorldTerrainSurvey survey, BlockPosition station, int x, int z, int qx, int qz, int height) {
        int inward = qx < 4 ? 1 : -1, across = qz < 4 ? 1 : -1;
        for (var step : List.of(new Tile(0, 0), new Tile(inward, 0), new Tile(0, across), new Tile(inward, across), new Tile(-inward, 0), new Tile(0, -across))) {
            int px = x + qx + step.x(), pz = z + qz + step.z(); var ground = survey.groundAt(px, pz);
            if (ground.isEmpty() || Math.abs(ground.getAsInt() - station.y()) > 1) continue;
            var support = new BlockPosition(px, ground.getAsInt(), pz);
            boolean open = soil(survey, support);
            for (int rise = 1; open && rise <= height; rise++) open = air(survey, support.offset(0, rise, 0));
            if (open) return Optional.of(support.offset(0, 1, 0));
        }
        return Optional.empty();
    }
    private static boolean soil(WorldTerrainSurvey survey, BlockPosition at) {
        return survey.cellAt(at).flatMap(NavigationCell::observedState).filter(state -> SOIL.contains(state.kind())).isPresent();
    }
    private static boolean air(WorldTerrainSurvey survey, BlockPosition at) {
        return survey.cellAt(at).flatMap(NavigationCell::observedState).filter(state -> AIR.contains(state.kind())).isPresent();
    }
    private static boolean passable(WorldTerrainSurvey survey, BlockPosition at) {
        return survey.cellAt(at).filter(cell -> cell.dry() && cell.shape().equals(NavigationShape.EMPTY)).isPresent();
    }
}
