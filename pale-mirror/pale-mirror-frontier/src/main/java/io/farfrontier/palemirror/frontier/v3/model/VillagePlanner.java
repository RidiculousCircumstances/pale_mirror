package io.farfrontier.palemirror.frontier.v3.model;

import java.util.*;

/** Composes a new town as a village: a main street that bends with the ground, a square with the hall, store, kitchen
 * and infirmary around it, one lane of crafts beside the store, and homes along a lane or along the street itself.
 * It only draws rectangles and lines on a height map. Buildings, ground and passages are admitted by their own owners. */
final class VillagePlanner {
    /** A building to place: its extent along its street and away from it, and how far its door lies to the right of the
     * middle for somebody leaving it. */
    record Item(int request, StructureKind kind, int width, int depth, int door) { }
    /** A parcel on the map, its side that faces the street, and the street point in front of its middle. */
    record Lot(Item item, int x0, int z0, int x1, int z1, FacilityFacing facing, int streetX, int streetZ) { }
    record Street(List<TerrainColumn> line, int half) { }
    /** All positions count from the corner of the land. */
    record Plan(List<Lot> lots, List<Street> streets, int squareX0, int squareZ0, int squareX1, int squareZ1,
                TerrainColumn centre, double cost) { }

    private static final double NO = 1e12;
    private static final int SQUARE = 18, SQUARE_HALF = 14, MAIN = 2, LANE = 1, EXIT = 42, TURN = 9;
    /** The street may climb one block in this many without being dug. */
    private static final int SAMPLE = 6;

    private record Box(Item item, int u0, int v0, int u1, int v1, int fu, int fv, int su, int sv) { }
    /** One attempt in the plan's own frame: the main street runs along u, the square lies before it in v. */
    private final class Draft {
        final int view, cu, cv, craft, home;
        final List<int[]> main;
        final List<Box> boxes = new ArrayList<>();
        final List<List<int[]>> lanes = new ArrayList<>();
        double cost;
        Draft(int view, int cu, int cv, int craft, int home, List<int[]> main) {
            this.view = view; this.cu = cu; this.cv = cv; this.craft = craft; this.home = home; this.main = main;
        }
        int at(int u) { return main.get(Math.clamp(u - main.getFirst()[0], 0, main.size() - 1))[1]; }
        int edge(int from, int to, int side) {
            int result = at(from);
            for (int u = from; u <= to; u++) result = side < 0 ? Math.min(result, at(u)) : Math.max(result, at(u));
            return result;
        }
    }
    private record Choice(Draft draft, double cost, int order) { }

    private final VillageLand land;
    private final Item hall, store, kitchen, infirmary;
    private final List<Item> left = new ArrayList<>(), right = new ArrayList<>(), homes = new ArrayList<>();
    private final int seed;
    private final int[] bounds;

    VillagePlanner(VillageLand land, List<Item> items, int seed) {
        this.land = land; this.seed = seed;
        hall = one(items, StructureKind.HALL); store = one(items, StructureKind.DEPOT);
        kitchen = one(items, StructureKind.KITCHEN); infirmary = one(items, StructureKind.INFIRMARY);
        int leftLength = 0, rightLength = 0;
        // Timber lies next to the store and the smoky furnace opposite; the rest fill the shorter side.
        var crafts = items.stream().filter(item -> !Set.of(StructureKind.HALL, StructureKind.DEPOT, StructureKind.KITCHEN, StructureKind.INFIRMARY,
                StructureKind.HOUSING, StructureKind.FARM).contains(item.kind())).sorted(Comparator.comparingInt((Item item) -> switch (item.kind()) {
            case WOODSHOP -> 0; case SMELTERY -> 1; case WORKSHOP -> 2; case FORGE -> 3; default -> 4; }).thenComparingInt(Item::request)).toList();
        for (var item : crafts)
            if (rightLength <= leftLength) { right.add(item); rightLength += item.width() + 1; } else { left.add(item); leftLength += item.width() + 1; }
        items.stream().filter(item -> item.kind() == StructureKind.HOUSING).forEach(homes::add);
        bounds = new int[]{-(SQUARE_HALF + 1 + store.width() + 3), -(SQUARE_HALF + 3), SQUARE_HALF + 3, SQUARE_HALF + 2 + kitchen.width(),
                SQUARE_HALF + 2 + kitchen.width() + 2 * (homeWidth() + 1)};
    }
    private static Item one(List<Item> items, StructureKind kind) {
        return items.stream().filter(item -> item.kind() == kind).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("a village needs its " + kind));
    }
    private int homeWidth() { return homes.stream().mapToInt(Item::width).max().orElse(1); }
    private int homeDepth() { return homes.stream().mapToInt(Item::depth).max().orElse(1); }
    private static int depth(List<Item> items) { return items.stream().mapToInt(Item::depth).max().orElse(0); }
    private int own(int index, int choices) { return Math.floorMod((seed * 31 + index) * 0x9E3779B1 >>> 7, choices); }

    /** Eight views of the same land let one plan be written for a single direction. */
    private static int[] map(int view, int u, int v) {
        int a = (view & 1) != 0 ? -u : u, b = (view & 2) != 0 ? -v : v;
        return (view & 4) != 0 ? new int[]{b + VillageLand.REACH, a + VillageLand.REACH} : new int[]{a + VillageLand.REACH, b + VillageLand.REACH};
    }
    private VillageLand.Ground ground(int view, int u0, int v0, int u1, int v1) {
        var a = map(view, u0, v0); var b = map(view, u1, v1);
        return land.ground(Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]), Math.max(a[1], b[1]));
    }
    private double level(int view, int u, int v) {
        var around = ground(view, u - 3, v - 3, u + 3, v + 3);
        return around == null ? Double.NaN : around.mean();
    }
    /** Digging a yard level with its street: uneven ground, height off the street, and steep ground extra. */
    private double cost(int view, Box box) {
        var ground = ground(view, box.u0(), box.v0(), box.u1(), box.v1()); double street = level(view, box.su(), box.sv());
        if (ground == null || Double.isNaN(street)) return NO;
        return ground.cells() * (ground.spread() + Math.max(0, Math.abs(ground.mean() - street) - .7) * 1.2 + Math.max(0, ground.spread() - 2.2) * 3);
    }
    private double climb(int view, List<int[]> line) {
        double cost = 0, last = Double.NaN;
        for (int i = 0; i < line.size(); i += SAMPLE) {
            double here = level(view, line.get(i)[0], line.get(i)[1]);
            if (Double.isNaN(here)) return NO;
            if (i > 0) { double rise = Math.abs(here - last), steep = Math.max(0, rise - 1); cost += 260 * steep * steep + 30 * rise; }
            last = here;
        }
        return cost;
    }
    /** The street keeps one line through each group of buildings and turns between the groups. */
    private List<int[]> street(int cu, int cv, int[] bends, int from, int to) {
        int[] at = new int[to - from + 1];
        for (int u = from; u <= to; u++) { int part = 0; while (part < bounds.length && u >= cu + bounds[part]) part++; at[u - from] = cv + bends[part]; }
        int middle = cu - from;
        for (int i = middle + 1; i < at.length; i++) at[i] = at[i - 1] + Integer.signum(at[i] - at[i - 1]);
        for (int i = middle - 1; i >= 0; i--) at[i] = at[i + 1] + Integer.signum(at[i] - at[i + 1]);
        var result = new ArrayList<int[]>(at.length);
        for (int u = from; u <= to; u++) result.add(new int[]{u, at[u - from]});
        return result;
    }
    private static Box onMain(Draft draft, Item item, int u, int side, int back) {
        int u0 = u - item.width() / 2, u1 = u0 + item.width() - 1, edge = draft.edge(u0 - 1, u1 + 1, side);
        int v0 = side < 0 ? edge - MAIN - back - item.depth() : edge + MAIN + 1 + back;
        return new Box(item, u0, v0, u1, v0 + item.depth() - 1, 0, -side, u, draft.at(u));
    }
    /** A lane that bends between its rows; its parcels keep clear of the line as it really runs. */
    private record Lane(List<int[]> line, int dir) {
        int at(int v) { return line.get(Math.clamp(dir * (v - line.getFirst()[1]), 0, line.size() - 1))[0]; }
        int edge(int from, int to, int side) {
            int result = at(from);
            for (int v = from; v <= to; v++) result = side < 0 ? Math.min(result, at(v)) : Math.max(result, at(v));
            return result;
        }
        Box box(Item item, int v, int side, int back) {
            int v0 = dir > 0 ? v : v - item.width() + 1, v1 = v0 + item.width() - 1, edge = edge(v0 - 1, v1 + 1, side), middle = v0 + item.width() / 2;
            int u0 = side < 0 ? edge - LANE - back - item.depth() : edge + LANE + 1 + back;
            return new Box(item, u0, v0, u0 + item.depth() - 1, v1, -side, 0, at(middle), middle);
        }
    }

    /** @param home 1 or -1 for a lane on that side, 2 for homes along the main street */
    private Draft draft(int view, int cu, int cv, int craft, int home, int[] craftBends, int[] homeBends, int[] bends) {
        int storeEdge = SQUARE_HALF + 1 + store.width(), beside = infirmary.width() / 2 + 1, gap = 5;
        int craftAt = cu - (craft > 0 ? beside : storeEdge) - depth(right) - LANE - gap;
        int homeAt = cu + (home > 0 ? beside : SQUARE_HALF + 1 + kitchen.width()) + homeDepth() + LANE + gap;
        int row = homeWidth() + 1, from = craftAt - depth(left) - LANE - 9;
        int to = home == 2 ? cu + SQUARE_HALF + 3 + kitchen.width() + (homes.size() + 1) / 2 * row + 4 : homeAt + homeDepth() + LANE + 9;
        var draft = new Draft(view, cu, cv, craft, home, street(cu, cv, bends, from, to));
        int top = cv - MAIN - 1, hallAt = cu - hall.width() / 2;
        draft.boxes.add(new Box(hall, hallAt, top - SQUARE - hall.depth(), hallAt + hall.width() - 1, top - SQUARE - 1, 0, 1, cu, cv));
        draft.boxes.add(onMain(draft, store, cu - SQUARE_HALF - 1 - store.width() + store.width() / 2, -1, 0));
        draft.boxes.add(onMain(draft, kitchen, cu + SQUARE_HALF + 1 + kitchen.width() / 2, -1, 0));
        draft.boxes.add(onMain(draft, infirmary, cu, 1, 1));
        crafts(draft, craftAt, craft, craftBends);
        if (home == 2) for (int i = 0; i < homes.size(); i++)
            draft.boxes.add(onMain(draft, homes.get(i), cu + SQUARE_HALF + 3 + kitchen.width() + row / 2 + i / 2 * row, i % 2 == 0 ? 1 : -1, own(i, 4)));
        else homes(draft, homeAt, home, homeBends);
        if (!clear(draft.boxes) || !open(draft)) { draft.cost = NO; return draft; }
        for (var box : draft.boxes) if ((draft.cost += cost(view, box)) >= NO) return draft;
        draft.cost += climb(view, draft.main) * 1.5;
        for (var lane : draft.lanes) draft.cost += climb(view, lane);
        var square = ground(view, cu - SQUARE_HALF, top - SQUARE, cu + SQUARE_HALF, top);
        draft.cost += square == null ? NO : square.cells() * square.spread() * 2;
        draft.cost += 8 * (Math.abs(cu) + Math.abs(cv)) + (craft < 0 ? 500 : 0) + (home == -1 ? 350 : home == 2 ? 150 : 0);
        if (!inside(draft)) draft.cost = NO;
        return draft;
    }
    private void crafts(Draft draft, int at, int dir, int[] bends) {
        int start = draft.edge(at - depth(left) - 6, at + depth(right) + 6, dir) + dir * (MAIN + 2);
        int length = Math.max(left.stream().mapToInt(item -> item.width() + 1).sum(), right.stream().mapToInt(item -> item.width() + 1).sum());
        var lane = lane(draft, at, dir, bends, start, start + dir * length, Math.max(1, length / 3)); int v = start;
        for (int i = 0; i < left.size(); i++) { draft.boxes.add(lane.box(left.get(i), v, -1, own(20 + i, 2))); v += dir * (left.get(i).width() + 1); }
        v = start;
        for (var item : right) { draft.boxes.add(lane.box(item, v, 1, 0)); v += dir * (item.width() + 1); }
    }
    private void homes(Draft draft, int at, int dir, int[] bends) {
        int start = draft.edge(at - homeDepth() - 7, at + homeDepth() + 7, dir) + dir * (MAIN + 2), row = homeWidth() + 1, last = homes.size() / 2 * 2;
        int end = start + dir * (last / 2 * row + 2); var lane = lane(draft, at, dir, bends, start, end, row);
        for (int i = 0; i < last; i++) draft.boxes.add(lane.box(homes.get(i), start + dir * (i / 2) * row, i % 2 == 0 ? -1 : 1, own(i, 4)));
        if (last == homes.size()) return;
        // The odd house closes the lane with its door before it.
        var item = homes.get(last); int u = lane.at(end), v0 = dir > 0 ? end + 2 : end - 1 - item.depth();
        int u0 = u - item.width() / 2 - item.door() * dir * (Integer.bitCount(draft.view) % 2 == 0 ? 1 : -1);
        draft.boxes.add(new Box(item, u0, v0, u0 + item.width() - 1, v0 + item.depth() - 1, 0, -dir, u, end));
    }
    private static Lane lane(Draft draft, int at, int dir, int[] bends, int start, int end, int row) {
        int u = at + bends[0]; var line = new ArrayList<int[]>();
        for (int v = draft.at(u); dir * (end - v) >= 0; v += dir) {
            u += Integer.signum(at + bends[Math.clamp((dir * (v - start) + 4) / row, 0, 2)] - u);
            line.add(new int[]{u, v});
        }
        draft.lanes.add(line);
        return new Lane(line, dir);
    }
    private static boolean clear(List<Box> boxes) {
        for (int i = 0; i < boxes.size(); i++) for (int j = i + 1; j < boxes.size(); j++) {
            var a = boxes.get(i); var b = boxes.get(j);
            if (a.u0() <= b.u1() && b.u0() <= a.u1() && a.v0() <= b.v1() && b.v0() <= a.v1()) return false;
        }
        return true;
    }
    /** No street, and not the square, runs over a yard. */
    private static boolean open(Draft draft) {
        int top = draft.cv - MAIN - 1;
        for (var box : draft.boxes) {
            if (box.u0() <= draft.cu + SQUARE_HALF && box.u1() >= draft.cu - SQUARE_HALF && box.v0() <= draft.cv && box.v1() >= top - SQUARE) return false;
            for (int u = box.u0() - MAIN; u <= box.u1() + MAIN; u++) if (draft.at(u) + MAIN >= box.v0() && draft.at(u) - MAIN <= box.v1()) return false;
            for (var lane : draft.lanes) for (int[] at : lane) if (at[1] + LANE >= box.v0() && at[1] - LANE <= box.v1()
                    && at[0] + LANE >= box.u0() && at[0] - LANE <= box.u1()) return false;
        }
        return true;
    }
    /** The whole street, not only its measured points, must lie on dry land. */
    private boolean inside(Draft draft) {
        for (int[] at : draft.main) if (ground(draft.view, at[0] - MAIN - 1, at[1] - MAIN - 1, at[0] + MAIN + 1, at[1] + MAIN + 1) == null) return false;
        for (var lane : draft.lanes) for (int[] at : lane) if (ground(draft.view, at[0] - LANE, at[1] - LANE, at[0] + LANE, at[1] + LANE) == null) return false;
        return true;
    }
    private static double turns(int[] bends) { return 60 * (Math.abs(bends[0] - bends[1]) + Math.abs(bends[1] - bends[2])); }
    private static double unlike(int[] bends, int[] wish) { double cost = 0; for (int i = 0; i < bends.length; i++) cost += 45 * Math.abs(bends[i] - wish[i]); return cost; }
    private static final List<int[]> LANE_BENDS = laneBends();
    private static List<int[]> laneBends() {
        var result = new ArrayList<int[]>();
        for (int a = -3; a <= 3; a++) for (int b = -3; b <= 3; b++) for (int c = -3; c <= 3; c++)
            if (Math.abs(a - b) <= 3 && Math.abs(b - c) <= 3) result.add(new int[]{a, b, c});
        return List.copyOf(result);
    }

    /** The best compositions, the cheapest first. */
    List<Plan> plans(int count) {
        int[] still = {0, 0, 0}, straight = new int[6];
        var best = new PriorityQueue<Choice>(Comparator.comparingDouble(Choice::cost).thenComparingInt(Choice::order).reversed()); int order = 0;
        for (int view = 0; view < 8; view++) for (int cu = -56; cu <= 56; cu += 8) for (int cv = -56; cv <= 56; cv += 8)
            for (int craft : new int[]{1, -1}) for (int home : new int[]{1, -1, 2}) {
                var draft = draft(view, cu, cv, craft, home, still, still, straight);
                if (draft.cost >= NO) continue;
                best.add(new Choice(draft, draft.cost, order++)); if (best.size() > 50) best.poll();
            }
        // On level ground nothing tells the street where to turn, so the town has its own slight bend.
        int[] wish = new int[6]; for (int i = 0; i < 6; i++) wish[i] = i == 2 ? 0 : (own(40 + i, 2) == 0 ? -1 : 1) * (3 + own(50 + i, 3));
        var refined = new ArrayList<Choice>();
        for (var choice : best.stream().sorted(Comparator.comparingInt(Choice::order)).toList()) refined.add(refine(choice, wish));
        return refined.stream().filter(choice -> choice.cost() < NO).sorted(Comparator.comparingDouble(Choice::cost).thenComparingInt(Choice::order))
                .limit(count).map(choice -> plan(choice.draft(), choice.cost())).toList();
    }
    private Choice refine(Choice choice, int[] wish) {
        int[] still = {0, 0, 0}, crafts = still, homes = still, bends = new int[6]; var base = choice.draft();
        int cu = base.cu, cv = base.cv; double cost = NO;
        for (int du = -4; du <= 4; du += 4) for (int dv = -4; dv <= 4; dv += 4) {
            var draft = draft(base.view, base.cu + du, base.cv + dv, base.craft, base.home, still, still, bends);
            if (draft.cost < cost) { cost = draft.cost; cu = draft.cu; cv = draft.cv; }
        }
        cost = NO; var result = base;
        for (int round = 0; round < 2; round++) {
            for (int part : new int[]{1, 0, 3, 4, 5}) { var from = bends; for (int value = -12; value <= 12; value++) {
                var next = from.clone(); next[part] = value;
                if (Math.abs(next[0] - next[1]) > TURN || Math.abs(next[1]) > TURN || Math.abs(next[3]) > TURN || Math.abs(next[3] - next[4]) > TURN
                        || Math.abs(next[4] - next[5]) > TURN) continue;
                var draft = draft(base.view, cu, cv, base.craft, base.home, crafts, homes, next);
                double total = draft.cost + unlike(next, wish) + turns(crafts) + turns(homes);
                if (total < cost) { cost = total; result = draft; bends = next; }
            } }
            for (boolean craft : base.home == 2 ? new boolean[]{true} : new boolean[]{true, false}) for (int[] next : LANE_BENDS) {
                int[] a = craft ? next : crafts, b = craft ? homes : next;
                var draft = draft(base.view, cu, cv, base.craft, base.home, a, b, bends);
                double total = draft.cost + unlike(bends, wish) + turns(a) + turns(b);
                if (total < cost) { cost = total; result = draft; crafts = a; homes = b; }
            }
        }
        return new Choice(result, cost, choice.order());
    }

    private Plan plan(Draft draft, double cost) {
        int view = draft.view; var main = new ArrayList<>(draft.main);
        exit(view, main, -1); exit(view, main, 1);
        var lots = new ArrayList<Lot>();
        for (var box : draft.boxes) {
            var a = map(view, box.u0(), box.v0()); var b = map(view, box.u1(), box.v1()); var street = map(view, box.su(), box.sv());
            var zero = map(view, 0, 0); var face = map(view, box.fu(), box.fv()); int fx = face[0] - zero[0], fz = face[1] - zero[1];
            var facing = Arrays.stream(FacilityFacing.values()).filter(value -> value.x() == fx && value.z() == fz).findFirst().orElseThrow();
            lots.add(new Lot(box.item(), Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]), Math.max(a[1], b[1]), facing, street[0], street[1]));
        }
        var streets = new ArrayList<Street>(); streets.add(new Street(columns(view, main), MAIN));
        for (var lane : draft.lanes) streets.add(new Street(columns(view, lane), LANE));
        int top = draft.cv - MAIN - 1; var a = map(view, draft.cu - SQUARE_HALF, top - SQUARE); var b = map(view, draft.cu + SQUARE_HALF, draft.cv); var centre = map(view, draft.cu, draft.cv);
        return new Plan(List.copyOf(lots), List.copyOf(streets), Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]), Math.max(a[1], b[1]),
                new TerrainColumn(centre[0], centre[1]), cost);
    }
    private static List<TerrainColumn> columns(int view, List<int[]> line) {
        return line.stream().map(at -> map(view, at[0], at[1])).map(at -> new TerrainColumn(at[0], at[1])).toList();
    }
    /** Outside the houses the main street may wander: least climb, few turns. */
    private void exit(int view, ArrayList<int[]> main, int side) {
        int wide = 30; var end = side < 0 ? main.getFirst() : main.getLast();
        double[][] cost = new double[EXIT + 1][2 * wide + 1]; int[][] from = new int[EXIT + 1][2 * wide + 1];
        for (var row : cost) Arrays.fill(row, NO);
        cost[0][wide] = 0;
        for (int i = 1; i <= EXIT; i++) for (int k = 0; k <= 2 * wide; k++) {
            int u = end[0] + side * i, v = end[1] + k - wide; double here = level(view, u, v);
            if (Double.isNaN(here)) continue;
            for (int d = -1; d <= 1; d++) {
                int prior = k + d;
                if (prior < 0 || prior > 2 * wide || cost[i - 1][prior] >= NO) continue;
                double rise = Math.abs(here - level(view, u - side, v + d)), total = cost[i - 1][prior] + 160 * rise * rise + 3 * rise + (d != 0 ? .35 : 0);
                if (total < cost[i][k]) { cost[i][k] = total; from[i][k] = prior; }
            }
        }
        int length = EXIT, last = -1;
        for (; length > 0; length--) {
            for (int k = 0; k <= 2 * wide; k++) if (cost[length][k] < NO && (last < 0 || cost[length][k] < cost[length][last])) last = k;
            if (last >= 0) break;
        }
        if (last < 0) return;
        var added = new ArrayList<int[]>();
        for (int i = length, k = last; i > 0; k = from[i][k], i--) added.add(new int[]{end[0] + side * i, end[1] + k - wide});
        if (side < 0) main.addAll(0, added); else { Collections.reverse(added); main.addAll(added); }
    }
}
