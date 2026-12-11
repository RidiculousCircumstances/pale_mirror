package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;

import java.util.*;
import java.util.function.*;

/** Generator-column coverage of a horizontal swept footprint, not collision or arrival authority. */
public final class GeographicSurfacePassage {
    public record Column(int x, int z) { }
    /** This producer classifies horizontal generator columns. Refining height
     * cannot change its question or start a second lookahead producer. */
    public record Footprint(double fromX, double fromZ, double toX, double toZ, double width) {
        public Footprint {
            if (!Double.isFinite(fromX) || !Double.isFinite(fromZ) || !Double.isFinite(toX) || !Double.isFinite(toZ)
                    || !Double.isFinite(width) || width <= 0 || width > 8) throw new IllegalArgumentException("invalid forecast footprint");
            fromX = fromX == 0 ? 0 : fromX; fromZ = fromZ == 0 ? 0 : fromZ;
            toX = toX == 0 ? 0 : toX; toZ = toZ == 0 ? 0 : toZ;
            if (fromX > toX || fromX == toX && fromZ > toZ) {
                double x = fromX, z = fromZ; fromX = toX; fromZ = toZ; toX = x; toZ = z;
            }
        }
    }
    public static Footprint footprint(TravelCorridor.Point a, TravelCorridor.Point b, double width) {
        return new Footprint(a.x(), a.z(), b.x(), b.z(), width);
    }
    private final List<Column> columns;
    private int next;
    private Boolean result;
    private Column refused;
    public GeographicSurfacePassage(TravelCorridor.Point a, TravelCorridor.Point b, double width) {
        if (!Double.isFinite(width) || width <= 0 || width > 8 || Math.abs(a.x()-b.x()) + Math.abs(a.z()-b.z()) > 2048)
            throw new IllegalArgumentException("forecast connector exceeds bounded footprint/length");
        double half = width/2, dx = b.x()-a.x(), dz = b.z()-a.z();
        var times = new TreeSet<Double>(); times.add(0.0); times.add(1.0);
        for (double offset : new double[]{-half, half}) {
            boundaries(times, a.x()+offset, dx); boundaries(times, a.z()+offset, dz);
        }
        var covered = new LinkedHashSet<Column>();
        Double previous = null;
        for (double t : times) {
            cover(covered, a.x()+dx*t, a.z()+dz*t, half);
            if (previous != null) { double middle = (previous+t)/2; cover(covered, a.x()+dx*middle, a.z()+dz*middle, half); }
            previous = t;
        }
        columns = List.copyOf(covered);
    }
    private static void boundaries(Set<Double> times, double origin, double delta) {
        if (delta == 0) return;
        for (int edge = (int)Math.ceil(Math.min(origin,origin+delta)); edge <= Math.floor(Math.max(origin,origin+delta)); edge++) {
            double t = (edge-origin)/delta; if (t > 0 && t < 1) times.add(t);
        }
    }
    private static void cover(Set<Column> found, double x, double z, double half) {
        for (int cx=(int)Math.floor(x-half+1e-7); cx<=Math.floor(x+half-1e-7); cx++)
            for (int cz=(int)Math.floor(z-half+1e-7); cz<=Math.floor(z+half-1e-7); cz++) found.add(new Column(cx,cz));
    }
    public Optional<Boolean> advance(Predicate<Column> dry, BooleanSupplier allowance) {
        while (result == null && next < columns.size() && allowance.getAsBoolean()) {
            var column = columns.get(next++);
            if (!dry.test(column)) { refused = column; result = false; }
        }
        if (next == columns.size() && result == null) result = true;
        return Optional.ofNullable(result);
    }
    public Optional<Column> refusedColumn() { return Optional.ofNullable(refused); }
    public List<Column> columns() { return columns; }
}
