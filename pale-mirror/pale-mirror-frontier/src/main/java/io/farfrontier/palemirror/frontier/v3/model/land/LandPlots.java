package io.farfrontier.palemirror.frontier.v3.model.land;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;

/** Picks whole plots of one compact district for any husbandry on land. The caller supplies only the ground that suits
 * it. Nothing is stored: the lattice is fixed to the world and the land already worked draws the next plots to itself,
 * so land rights stay the only register. */
public final class LandPlots {
    /** Square plots of {@code side} cells with walkable passages between them. A plot is worth opening when at least
     * {@code usablePermille} of it is suitable; a district is chosen with {@code marginPermille} of room to grow.
     * Level ground is worth a farther walk: a plot whose cells lie one block off its own level on average counts as
     * {@code levelWalk} blocks farther away. */
    public record Rules(int side, int passage, int usablePermille, int marginPermille, int levelWalk) {
        public Rules(int side, int passage, int usablePermille, int marginPermille) { this(side, passage, usablePermille, marginPermille, 0); }
        public Rules preferringLevel(int walk) { return new Rules(side, passage, usablePermille, marginPermille, walk); }
        public Rules {
            if (side < 2 || side > 32 || passage < 0 || passage > 4 || usablePermille < 1 || usablePermille > 1000
                    || marginPermille < 0 || marginPermille > 4000 || levelWalk < 0 || levelWalk > 512) throw new IllegalArgumentException("invalid land plot rules");
        }
        int pitch() { return side + passage; }
        /** Passages stay unsown; a store may stand where two of them cross. */
        public boolean passage(int x, int z) { return Math.floorMod(x, pitch()) >= side || Math.floorMod(z, pitch()) >= side; }
        public String canonicalText() { return "plots=" + side + ":" + passage + ":" + usablePermille + ":" + marginPermille + (levelWalk == 0 ? "" : ":level" + levelWalk); }
        /** Extra walk, in blocks, that the unevenness of these cells is worth. */
        public long unevenWalk(int[] heights) { return levelWalk == 0 ? 0 : levelWalk * uneven(heights, level(heights)) / 1000; }
    }
    /** The middle height, so that a mound or a pit does not move the level of the ground around it. */
    private static int level(int[] heights) { return heights.length == 0 ? 0 : Arrays.stream(heights).sorted().toArray()[(heights.length - 1) / 2]; }
    /** Average distance from the level, in thousandths of a block. */
    private static long uneven(int[] heights, int level) {
        return heights.length == 0 ? 0 : 1000 * Arrays.stream(heights).mapToLong(y -> Math.abs((long) y - level)).sum() / heights.length;
    }
    private record Tile(int x, int z) { }
    private static final class Plot {
        final int x, z;
        final List<SurfaceAnchor> free = new ArrayList<>();
        private final List<Integer> heights = new ArrayList<>();
        int worked, level;
        long uneven;
        Plot(Tile tile, Rules rules) { x = tile.x() * rules.pitch() + rules.side() / 2; z = tile.z() * rules.pitch() + rules.side() / 2; }
        void add(SurfaceAnchor cell, boolean open) { heights.add(cell.y()); if (open) free.add(cell); else worked++; }
        void measure() {
            var all = heights.stream().mapToInt(Integer::intValue).toArray();
            level = LandPlots.level(all); uneven = LandPlots.uneven(all, level);
        }
        long distance(int toX, int toZ) { return Math.abs((long) x - toX) + Math.abs((long) z - toZ); }
        long distance(Plot other) { return distance(other.x, other.z); }
    }
    private record District(long cost, Plot seed, List<Plot> plots) { }
    private static final int REACH = 8;
    private static final Comparator<SurfaceAnchor> CELLS = Comparator.comparingInt(SurfaceAnchor::x)
            .thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y);
    private static final Comparator<Plot> PLOTS = Comparator.<Plot>comparingInt(plot -> plot.x).thenComparingInt(plot -> plot.z);

    /** @param share cells one worker takes on one walk from home
     *  @param need new cells the district should have room for
     *  @param limit cells to open now; near plots come first, a begun plot is finished before another is opened */
    public static List<SurfaceAnchor> choose(Rules rules, int share, SurfaceAnchor home, Collection<SurfaceAnchor> suitable,
            Collection<SurfaceAnchor> worked, int need, int limit) {
        if (share < 1 || need < 1 || limit < 1) throw new IllegalArgumentException("empty land plot request");
        var plots = new HashMap<Tile, Plot>();
        for (var cell : suitable) if (!rules.passage(cell.x(), cell.z())) at(plots, rules, cell).add(cell, true);
        for (var cell : worked) at(plots, rules, cell).add(cell, false);
        plots.values().forEach(Plot::measure);
        var used = plots.values().stream().filter(plot -> plot.worked > 0).sorted(PLOTS).toList();
        int whole = rules.side() * rules.side();
        plots.values().removeIf(plot -> plot.free.isEmpty()
                || 1000L * (plot.free.size() + plot.worked) < (long) rules.usablePermille() * whole);
        long wanted = Math.ceilDiv((long) need * (1000 + rules.marginPermille()), 1000);
        District best = null;
        for (var entry : plots.entrySet().stream().sorted(Comparator.comparingInt((Map.Entry<Tile, Plot> value) -> value.getKey().x())
                .thenComparingInt(value -> value.getKey().z())).toList()) {
            var district = around(entry.getKey(), entry.getValue(), plots, used, home, rules, share, wanted);
            if (best == null || district.cost() < best.cost()) best = district;
        }
        if (best == null) return List.of();
        var result = new ArrayList<SurfaceAnchor>();
        var order = best.plots().stream().sorted(Comparator.<Plot>comparingInt(plot -> plot.worked > 0 ? 0 : 1)
                .thenComparingLong(plot -> plot.distance(home.x(), home.z())).thenComparing(PLOTS)).toList();
        for (var plot : order) for (var cell : plot.free.stream().sorted(CELLS).toList()) {
            if (result.size() == limit) return List.copyOf(result);
            result.add(cell);
        }
        return List.copyOf(result);
    }

    /** Walking is paid once per share of cells: from home, across the district and from the land already in use. Gaps in
     * a plot are paid on every cell. Mounds in a plot, and a plot above or below the first one, are paid as a longer walk. A district short of room is charged for the second one it will need. */
    private static District around(Tile centre, Plot seed, Map<Tile, Plot> plots, List<Plot> used, SurfaceAnchor home,
            Rules rules, int share, long wanted) {
        int whole = rules.side() * rules.side();
        var chosen = new ArrayList<Plot>();
        long room = 0, cost = 0;
        long apart = used.stream().mapToLong(seed::distance).min().orElse(0);
        for (int ring = 0; ring <= REACH && room < wanted; ring++) for (int dx = -ring; dx <= ring; dx++)
            for (int dz = -ring; dz <= ring; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != ring || room >= wanted) continue;
                var plot = plots.get(new Tile(centre.x() + dx, centre.z() + dz));
                if (plot == null) continue;
                long cells = Math.min(plot.free.size(), wanted - room);
                long walk = 2 * (plot.distance(home.x(), home.z()) + plot.distance(seed) + apart
                        + rules.levelWalk() * (plot.uneven + 1000L * Math.abs(plot.level - seed.level)) / 1000);
                cost += cells * (1000 * walk / share + 1000L * whole / (plot.free.size() + plot.worked));
                room += cells; chosen.add(plot);
            }
        return new District(cost / room * (2 * wanted - room) / wanted, seed, chosen);
    }
    private static Plot at(Map<Tile, Plot> plots, Rules rules, SurfaceAnchor cell) {
        return plots.computeIfAbsent(new Tile(Math.floorDiv(cell.x(), rules.pitch()), Math.floorDiv(cell.z(), rules.pitch())),
                tile -> new Plot(tile, rules));
    }
    private LandPlots() { }
}
