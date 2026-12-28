package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.agriculture.ArableGround;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingVolume;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.*;
import io.farfrontier.palemirror.frontier.v3.model.work.WorkRules;
import io.farfrontier.palemirror.frontier.v3.worldgen.RainfedAgronomyRules;
import java.util.*;

/** Weighs places for a new town's farm. The farm belongs to its fields, not to the streets: a day of walks to the
 * cells is set against a day of walks to town, so good land may draw it far away while poor land never does. */
final class FarmsteadPlanner {
    /** What the choice needs from the balance. Absent rules keep the farm among the town's other buildings. */
    record Rules(WorkRules work, int residents, Optional<RainfedAgronomyRules> rainfed, boolean openSky) {
        Rules { Objects.requireNonNull(work); Objects.requireNonNull(rainfed);
            if (residents < 1) throw new IllegalArgumentException("a farmstead serves an inhabited town"); }
        /** A town of thirty keeps some eight hundred cells sown, and each is visited every other day. */
        private int cells() { return residents * io.farfrontier.palemirror.frontier.v3.model.agriculture.CultivationRules.CELLS_PER_RESIDENT; }
        private long fieldTrips() { return Math.max(1, cells() / (2L * work.fieldShare())); }
        /** Two farmers in every nine residents come and go, eat in town, and a few loads leave daily. */
        private long townTrips() { return Math.max(1, residents * 2L / 3); }
    }
    /** Wooded cells wait for the axe, so they count as farther land. */
    private record Tile(int x, int z, int open, int wooded, long uneven) { }
    private record Place(TerrainColumn column, long cost) { }
    private static final int STEP = 8, YARD = 16, UNKNOWN_LAND = 512, CLEARING_WALK = 48;

    private final SettlementLayoutTerrain terrain;
    private final Collection<BuildingVolume> plots;
    private final BlockPosition centre;
    private final Rules rules;
    private final SettlementTerritory town;
    /** Street cells beyond the last yards of a village. Its farm stands by the road out of town, not behind the hall. */
    private final List<TerrainColumn> roads;
    private Map<TerrainColumn, TerrainColumn> trails;

    FarmsteadPlanner(SettlementLayoutTerrain terrain, Collection<BuildingVolume> plots, BlockPosition centre, Rules rules, List<TerrainColumn> main) {
        this.terrain = terrain; this.plots = List.copyOf(plots); this.centre = centre; this.rules = rules;
        town = SettlementTerritory.around(plots, rules.work().townMargin());
        roads = main.stream().filter(at -> !town.contains(at.x(), at.z())).toList();
    }
    boolean outside(BuildingVolume parcel) {
        return parcel.max().x() <= town.minX() || parcel.min().x() > town.maxX() || parcel.max().z() <= town.minZ() || parcel.min().z() > town.maxZ();
    }
    /** Best places first. Whether a building fits there is asked by the layout, only until one does. */
    List<TerrainColumn> places() {
        int reach = rules.work().farmReach(), side = rules.work().plots().side(), pitch = side + rules.work().plots().passage();
        var grounds = new HashMap<TerrainColumn, List<Integer>>(); var wooded = new HashMap<TerrainColumn, Integer>();
        for (int x = centre.x() - reach; x <= centre.x() + reach; x++) for (int z = centre.z() - reach; z <= centre.z() + reach; z++)
            if (!town.contains(x, z) && !rules.work().plots().passage(x, z)) {
                var land = rules.openSky() ? terrain.land(x, z, rules.rainfed()) : terrain.arable(x, z, rules.rainfed()) ? ArableGround.OPEN : ArableGround.NONE;
                if (land == ArableGround.NONE) continue;
                var tile = new TerrainColumn(Math.floorDiv(x, pitch), Math.floorDiv(z, pitch));
                grounds.computeIfAbsent(tile, key -> new ArrayList<>()).add(terrain.supportYAt(x, z));
                if (land == ArableGround.WOODED) wooded.merge(tile, 1, Integer::sum);
            }
        var tiles = grounds.entrySet().stream().filter(entry -> 1000L * entry.getValue().size() >= (long) rules.work().plots().usablePermille() * side * side)
                .map(entry -> new Tile(entry.getKey().x() * pitch + side / 2, entry.getKey().z() * pitch + side / 2,
                        entry.getValue().size() - wooded.getOrDefault(entry.getKey(), 0), wooded.getOrDefault(entry.getKey(), 0),
                        rules.work().plots().unevenWalk(entry.getValue().stream().mapToInt(Integer::intValue).toArray())))
                .sorted(Comparator.comparingInt(Tile::x).thenComparingInt(Tile::z)).toList();
        var result = new ArrayList<Place>();
        for (int x = centre.x() - reach; x <= centre.x() + reach; x += STEP) for (int z = centre.z() - reach; z <= centre.z() + reach; z += STEP)
            if (!town.contains(x, z)) result.add(new Place(new TerrainColumn(x, z), cost(tiles, x, z)));
        return result.stream().sorted(Comparator.comparingLong(Place::cost).thenComparingInt(place -> place.column().x())
                .thenComparingInt(place -> place.column().z())).map(Place::column).toList();
    }
    private long cost(List<Tile> tiles, int x, int z) {
        // Distance and size of a tile share one sortable number. Uneven land counts as farther land.
        var near = tiles.stream().filter(tile -> Math.max(Math.abs(tile.x() - x), Math.abs(tile.z() - z)) > YARD)
                .flatMapToLong(tile -> {
                    long far = Math.abs((long) tile.x() - x) + Math.abs((long) tile.z() - z) + tile.uneven(); long open = far << 16 | tile.open();
                    return tile.wooded() == 0 ? java.util.stream.LongStream.of(open) : java.util.stream.LongStream.of(open, far + CLEARING_WALK << 16 | tile.wooded());
                }).sorted().toArray();
        long left = rules.cells(), walk = 0;
        for (long tile : near) {
            if (left == 0) break;
            long cells = Math.min(left, tile & 0xffff);
            walk += cells * (tile >> 16); left -= cells;
        }
        walk += left * UNKNOWN_LAND;
        return rules.fieldTrips() * walk / rules.cells() + rules.townTrips() * townWalk(x, z)
                + (rules.fieldTrips() + rules.townTrips()) * rules.work().plots().unevenWalk(yard(x, z));
    }
    /** The farm's own yard is chosen by the same measure as its fields. */
    private int[] yard(int x, int z) {
        var heights = new ArrayList<Integer>();
        for (int dx = -YARD / 2; dx <= YARD / 2; dx += 2) for (int dz = -YARD / 2; dz <= YARD / 2; dz += 2)
            terrain.knownSupportYAt(x + dx, z + dz).ifPresent(heights::add);
        return heights.stream().mapToInt(Integer::intValue).toArray();
    }
    private long townWalk(int x, int z) {
        if (roads.isEmpty()) return Math.abs((long) x - centre.x()) + Math.abs((long) z - centre.z());
        return roads.stream().mapToLong(at -> Math.abs((long) x - at.x()) + Math.abs((long) z - at.z())
                + Math.abs((long) at.x() - centre.x()) + Math.abs((long) at.z() - centre.z())).min().orElseThrow();
    }
    /** Ground cells of the shortest track from a farm door to the streets, the street cell included. */
    Optional<List<BlockPosition>> trail(BlockPosition door, Set<BlockPosition> streets) {
        if (trails == null) trails = tracks(streets);
        var step = trails.get(new TerrainColumn(door.x(), door.z()));
        if (step == null) return Optional.empty();
        var result = new ArrayList<BlockPosition>();
        while (true) {
            result.add(new BlockPosition(step.x(), terrain.supportYAt(step.x(), step.z()), step.z()));
            var next = trails.get(step);
            if (next.equals(step)) return Optional.of(result);
            step = next;
        }
    }
    /** Next column towards the streets; a street column leads to itself. */
    private Map<TerrainColumn, TerrainColumn> tracks(Set<BlockPosition> streets) {
        int reach = rules.work().farmReach() + 2 * YARD;
        var result = new HashMap<TerrainColumn, TerrainColumn>(); var queue = new ArrayDeque<TerrainColumn>();
        streets.stream().map(point -> new TerrainColumn(point.x(), point.z())).sorted(Comparator.comparingInt(TerrainColumn::x)
                .thenComparingInt(TerrainColumn::z)).forEach(street -> { result.put(street, street); queue.add(street); });
        while (!queue.isEmpty()) {
            var from = queue.remove(); int height = terrain.supportYAt(from.x(), from.z());
            for (var facing : FacilityFacing.values()) {
                var next = new TerrainColumn(from.x() + facing.x(), from.z() + facing.z());
                if (result.containsKey(next) || Math.abs(next.x() - centre.x()) > reach || Math.abs(next.z() - centre.z()) > reach) continue;
                var ground = terrain.knownSupportYAt(next.x(), next.z());
                if (ground.isEmpty() || Math.abs(ground.getAsInt() - height) > 1 || !open(next, ground.getAsInt())) continue;
                result.put(next, from); queue.add(next);
            }
        }
        return result;
    }
    private boolean open(TerrainColumn column, int ground) {
        if (plots.stream().anyMatch(plot -> column.x() >= plot.min().x() && column.x() < plot.max().x()
                && column.z() >= plot.min().z() && column.z() < plot.max().z())) return false;
        if (terrain.survey().cellAt(new BlockPosition(column.x(), ground, column.z())).filter(NavigationCell::dry).isEmpty()) return false;
        for (int rise = 1; rise <= 3; rise++) if (terrain.survey().cellAt(new BlockPosition(column.x(), ground + rise, column.z()))
                .filter(cell -> cell.dry() && cell.shape().equals(NavigationShape.EMPTY)).isEmpty()) return false;
        return true;
    }
}
