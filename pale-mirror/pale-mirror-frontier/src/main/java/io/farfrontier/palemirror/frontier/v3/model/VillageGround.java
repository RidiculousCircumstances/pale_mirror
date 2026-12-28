package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.buildings.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.util.*;

/** One common ground for a new village: streets are level across and climb gently, a yard lies level with its street,
 * and grass slopes join both to the land around. The result is an ordinary survey, so every later reader sees the
 * prepared land as the land. */
final class VillageGround {
    /** One block of climb in five along a street, one in two on a bank; no place is dug or filled deeper than this. */
    private static final double GRADE = 1 / 5.0, BANK = 1 / 2.0;
    static final int DEEPEST = 8;
    /** Free height over streets and yards. */
    private static final int ROOM = 24;
    private static final Set<String> HANGING = Set.of("minecraft:bee_nest", "minecraft:vine", "minecraft:cocoa");
    enum Use { LAND, STREET, SQUARE, YARD, TRACK }
    static final class Unsuitable extends IllegalArgumentException { Unsuitable(String reason) { super(reason); } }

    private final TerrainSurfacePlan natural;
    private final VillageLand land;
    private final List<SettlementLayoutPlanner.Request> requests;
    private final int[][] level = new int[VillageLand.SIDE][VillageLand.SIDE];
    private final Use[][] use = new Use[VillageLand.SIDE][VillageLand.SIDE];
    private final int square;
    private int moved, deepest;

    VillageGround(TerrainSurfacePlan natural, VillageLand land, VillagePlanner.Plan plan, List<SettlementLayoutPlanner.Request> requests) {
        this.natural = natural; this.land = land; this.requests = List.copyOf(requests);
        for (var row : use) Arrays.fill(row, Use.LAND);
        var middle = land.ground(plan.squareX0(), plan.squareZ0(), plan.squareX1(), plan.squareZ1());
        if (middle == null) throw new Unsuitable("square lies on closed ground");
        square = (int) Math.round(middle.mean());
        streets(plan);
        for (int x = plan.squareX0(); x <= plan.squareX1(); x++) for (int z = plan.squareZ0(); z <= plan.squareZ1(); z++) put(x, z, square, Use.SQUARE);
        for (var lot : plan.lots()) yard(lot, requests.get(lot.item().request()));
        for (int x = 0; x < VillageLand.SIDE; x++) for (int z = 0; z < VillageLand.SIDE; z++)
            if (use[x][z] != Use.LAND && Math.abs(level[x][z] - land.height(x, z)) > DEEPEST) throw new Unsuitable("village needs too deep earthwork");
        banks();
    }
    SettlementLayoutPlanner.Request request(VillagePlanner.Lot lot) { return requests.get(lot.item().request()); }
    int moved() { return moved; }
    int deepest() { return deepest; }
    Use use(int x, int z) { return use[x][z]; }

    private void put(int x, int z, int y, Use kind) {
        if (land.closed(x, z)) throw new Unsuitable("village crosses closed ground");
        level[x][z] = y; use[x][z] = kind;
    }
    private void streets(VillagePlanner.Plan plan) {
        var wish = new LinkedHashMap<TerrainColumn, Double>();
        for (var street : plan.streets()) for (var at : street.line()) wish.computeIfAbsent(at, key -> {
            var around = land.ground(at.x() - 3, at.z() - 3, at.x() + 3, at.z() + 3);
            if (around == null) throw new Unsuitable("street lies on closed ground");
            return around.mean();
        });
        var above = spread(wish, GRADE); var negative = new LinkedHashMap<TerrainColumn, Double>();
        wish.forEach((at, y) -> negative.put(at, -y)); var below = spread(negative, GRADE);
        // The square is level; its street reaches that level at the usual grade on both sides.
        var fixed = new LinkedHashMap<TerrainColumn, Double>();
        for (var at : wish.keySet()) fixed.put(at, at.x() >= plan.squareX0() && at.x() <= plan.squareX1() && at.z() >= plan.squareZ0() && at.z() <= plan.squareZ1() ? 0.0 : 1e6);
        var away = spread(fixed, GRADE); var lines = new HashMap<TerrainColumn, Integer>();
        for (var at : wish.keySet()) lines.put(at, (int) Math.round(Math.clamp((above.get(at) - below.get(at)) / 2, square - away.get(at), square + away.get(at))));
        var near = new int[VillageLand.SIDE][VillageLand.SIDE]; for (var row : near) Arrays.fill(row, Integer.MAX_VALUE);
        for (var street : plan.streets()) for (var at : street.line()) for (int dx = -street.half(); dx <= street.half(); dx++) for (int dz = -street.half(); dz <= street.half(); dz++) {
            int x = at.x() + dx, z = at.z() + dz, far = dx * dx + dz * dz;
            if (far < near[x][z]) { near[x][z] = far; put(x, z, lines.get(at), Use.STREET); }
        }
    }
    /** Lowers values until neighbours differ by no more than the grade. */
    private static Map<TerrainColumn, Double> spread(Map<TerrainColumn, Double> values, double grade) {
        record Step(double value, int order, TerrainColumn at) { }
        var result = new HashMap<>(values); var queue = new PriorityQueue<Step>(Comparator.comparingDouble(Step::value).thenComparingInt(Step::order)); int order = 0;
        for (var entry : values.entrySet()) queue.add(new Step(entry.getValue(), order++, entry.getKey()));
        while (!queue.isEmpty()) {
            var step = queue.remove(); if (step.value() > result.get(step.at())) continue;
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                var next = new TerrainColumn(step.at().x() + dx, step.at().z() + dz); var known = result.get(next);
                if (known != null && known > step.value() + grade + 1e-9) { result.put(next, step.value() + grade); queue.add(new Step(step.value() + grade, order++, next)); }
            }
        }
        return result;
    }
    /** The street cell straight before the door gives the yard its level. */
    TerrainColumn access(VillagePlanner.Lot lot, SettlementLayoutPlanner.Request request) {
        var definition = BuildingCatalog.standard().require(request.content(), request.function());
        var door = definition.placement(anchor(lot, definition), lot.facing()).world(definition.primaryEntranceDefinition().supports().getFirst());
        int x = door.x() - land.originX, z = door.z() - land.originZ;
        for (int step = 0; step < 48 && VillageLand.inside(x, z); step++, x += lot.facing().x(), z += lot.facing().z())
            if (use[x][z] == Use.STREET || use[x][z] == Use.SQUARE) return new TerrainColumn(x, z);
        throw new Unsuitable("no street before the door of " + request.buildingId());
    }
    /** Horizontal anchor that puts the parcel exactly on the lot. */
    BlockPosition anchor(VillagePlanner.Lot lot, BuildingDefinition definition) {
        var relative = definition.placement(new BlockPosition(0, 0, 0), lot.facing()).volume(definition.parcel());
        return new BlockPosition(land.originX + lot.x0() - relative.min().x(), 0, land.originZ + lot.z0() - relative.min().z());
    }
    private void yard(VillagePlanner.Lot lot, SettlementLayoutPlanner.Request request) {
        var ground = land.ground(lot.x0(), lot.z0(), lot.x1(), lot.z1()); var access = access(lot, request);
        if (ground == null) throw new Unsuitable("yard lies on closed ground");
        int street = level[access.x()][access.z()];
        int y = use[access.x()][access.z()] == Use.SQUARE ? street : Math.clamp(Math.round(ground.mean()), street - 1, street + 1);
        for (int x = lot.x0(); x <= lot.x1(); x++) for (int z = lot.z0(); z <= lot.z1(); z++) {
            if (use[x][z] != Use.LAND) throw new Unsuitable("street crosses a yard");
            put(x, z, y, Use.YARD);
        }
    }
    /** The farm is chosen later, on the prepared land. Its yard and track join the same ground. */
    boolean addFarm(BuildingVolume parcel, int y, Set<BlockPosition> track) {
        int x0 = parcel.min().x() - land.originX, z0 = parcel.min().z() - land.originZ, x1 = parcel.max().x() - 1 - land.originX, z1 = parcel.max().z() - 1 - land.originZ;
        if (land.ground(x0, z0, x1, z1) == null) return false;
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) if (use[x][z] == Use.LAND) put(x, z, y, Use.YARD);
        for (var at : track) {
            int x = at.x() - land.originX, z = at.z() - land.originZ;
            if (VillageLand.inside(x, z) && !land.closed(x, z) && use[x][z] == Use.LAND) put(x, z, at.y(), Use.TRACK);
        }
        banks();
        return true;
    }
    private void banks() {
        double[][] high = slope(1), low = slope(-1); moved = deepest = 0;
        for (int x = 0; x < VillageLand.SIDE; x++) for (int z = 0; z < VillageLand.SIDE; z++) {
            int before = land.height(x, z);
            if (use[x][z] == Use.LAND) {
                int y = before;
                if (!land.closed(x, z)) {
                    y = Math.max(Math.min(y, (int) Math.floor(high[x][z] + .5)), (int) Math.ceil(-low[x][z] - .5));
                    y = Math.clamp(y, before - DEEPEST, before + DEEPEST);
                    if (y < before && shore(x, z)) y = before; // a cut beside water would let it in
                }
                level[x][z] = y;
            }
            if (!land.closed(x, z)) { moved += Math.abs(level[x][z] - before); deepest = Math.max(deepest, Math.abs(level[x][z] - before)); }
        }
    }
    private boolean shore(int x, int z) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (VillageLand.inside(x + dx, z + dz) && land.closed(x + dx, z + dz)) return true;
        return false;
    }
    private double[][] slope(int sign) {
        record Step(double value, int x, int z) { }
        var result = new double[VillageLand.SIDE][VillageLand.SIDE]; var queue = new PriorityQueue<Step>(Comparator.comparingDouble(Step::value));
        for (int x = 0; x < VillageLand.SIDE; x++) for (int z = 0; z < VillageLand.SIDE; z++) {
            result[x][z] = use[x][z] == Use.LAND ? 1e9 : sign * level[x][z];
            if (use[x][z] != Use.LAND) queue.add(new Step(result[x][z], x, z));
        }
        while (!queue.isEmpty()) {
            var step = queue.remove(); if (step.value() > result[step.x()][step.z()]) continue;
            for (var facing : FacilityFacing.values()) {
                int x = step.x() + facing.x(), z = step.z() + facing.z(); double value = step.value() + BANK;
                if (VillageLand.inside(x, z) && use[x][z] == Use.LAND && result[x][z] > value + 1e-9) { result[x][z] = value; queue.add(new Step(value, x, z)); }
            }
        }
        return result;
    }

    TerrainSurfacePlan terrain() {
        var survey = natural.surveyedTerrain().orElseThrow(); var data = survey.data(); var preparation = natural.preparation();
        var air = block(data, "minecraft:air"); var dirt = block(data, "minecraft:dirt");
        var works = new HashMap<BlockPosition, NavigationCell>(); var grounds = new HashMap<TerrainColumn, Integer>();
        var trees = new HashSet<BlockPosition>();
        // A tree cannot stand on moved ground. One that cannot be cleared whole keeps its natural place.
        for (int x = 0; x < VillageLand.SIDE; x++) for (int z = 0; z < VillageLand.SIDE; z++) {
            int before = land.height(x, z); if (land.closed(x, z) || level[x][z] == before) continue;
            var foot = new BlockPosition(land.originX + x, before + 1, land.originZ + z);
            if (trees.contains(foot) || survey.cellAt(foot).filter(preparation::naturalLog).isEmpty()) continue;
            try { var tree = new LinkedHashSet<BlockPosition>(); InitialPavingPreparation.clearTree(natural, foot, tree); trees.addAll(tree); }
            catch (IllegalArgumentException tooLarge) {
                if (use[x][z] != Use.LAND) throw new Unsuitable("a village place holds a tree too large to clear");
                level[x][z] = before;
            }
        }
        trees.forEach(at -> works.put(at, air));
        // What hung on a cleared tree goes with it.
        for (var at : trees) for (var facing : FacilityFacing.values()) {
            var beside = at.offset(facing.x(), 0, facing.z());
            if (!trees.contains(beside) && survey.cellAt(beside).flatMap(NavigationCell::observedState).filter(state -> HANGING.contains(state.kind())).isPresent()) works.put(beside, air);
        }
        for (int x = 0; x < VillageLand.SIDE; x++) for (int z = 0; z < VillageLand.SIDE; z++) {
            int before = land.height(x, z), after = level[x][z]; if (land.closed(x, z)) continue;
            int wx = land.originX + x, wz = land.originZ + z;
            if (use[x][z] != Use.LAND && use[x][z] != Use.TRACK) for (int y = before + 1; y <= before + ROOM; y++) {
                // Shrubs, stones and ledges go; trees are cleared with their crowns by the usual preparation of the site.
                var at = new BlockPosition(wx, y, wz);
                if (survey.cellAt(at).filter(value -> value.dry() && !value.equals(air) && !leavesOrLog(value)).isPresent()) works.put(at, air);
            }
            if (after == before) continue;
            var surface = survey.cellAt(new BlockPosition(wx, before, wz)).filter(cell -> cell.shape().equals(NavigationShape.FULL)).orElse(dirt);
            var under = survey.cellAt(new BlockPosition(wx, after - 1, wz));
            if (after < before && (under.isEmpty() || survey.cellAt(new BlockPosition(wx, after, wz)).isEmpty())) throw new Unsuitable("earthwork goes below the survey");
            if (after < before && !under.orElseThrow().shape().equals(NavigationShape.FULL)) works.put(new BlockPosition(wx, after - 1, wz), dirt);
            for (int y = before; y < after; y++) works.put(new BlockPosition(wx, y, wz), dirt);
            works.put(new BlockPosition(wx, after, wz), surface);
            for (int y = after + 1; y <= before + 3; y++) {
                var at = new BlockPosition(wx, y, wz); var cell = survey.cellAt(at);
                if (y <= before || cell.filter(value -> value.dry() && !value.equals(air) && !leavesOrLog(value)).isPresent()) works.put(at, air);
            }
            grounds.put(new TerrainColumn(wx, wz), after);
        }
        return TerrainSurfacePlan.surveyed(survey.prepared(data.worked(works, grounds))).withPreparation(preparation);
    }
    private static boolean leavesOrLog(NavigationCell cell) {
        return cell.observedState().filter(state -> state.kind().endsWith("_leaves") || state.kind().endsWith("_log")).isPresent();
    }
    private static NavigationCell block(SurveyedTerrain data, String kind) {
        var state = new NavigationBlockState(kind, Map.of());
        return data.palette().stream().filter(cell -> cell.observedState().equals(Optional.of(state))).findFirst()
                .orElseGet(() -> BuildingCollisionCatalog.standard(state).flatMap(NavigationObservation::cell).orElseThrow());
    }
}
