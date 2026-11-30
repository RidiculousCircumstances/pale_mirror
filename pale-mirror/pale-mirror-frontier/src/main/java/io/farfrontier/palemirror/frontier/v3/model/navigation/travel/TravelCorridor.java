package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;

import java.util.*;

/** Geographic forecast polyline. Its points are not confirmed Minecraft supports or arrival receipts. */
public final class TravelCorridor {
    public static final int MAX_POINTS = 65_536;
    public record Point(double x, double y, double z) {
        public Point {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
                throw new IllegalArgumentException("non-finite geographic position");
        }
        public double distance(Point other) { return Math.hypot(Math.hypot(x - other.x, z - other.z), y - other.y); }
        Point between(Point other, double fraction) {
            return new Point(x + (other.x - x) * fraction, y + (other.y - y) * fraction, z + (other.z - z) * fraction);
        }
    }
    private final String geography;
    private final List<Point> points;
    private final List<Double> costs;
    private final double[] cumulative;
    private final int hash;
    public TravelCorridor(String geography, List<Point> points, List<Double> costs) {
        this.geography = Objects.requireNonNull(geography);
        this.points = List.copyOf(points); this.costs = List.copyOf(costs);
        if (geography.isBlank() || points.isEmpty() || points.size() > MAX_POINTS || costs.size() != points.size() - 1)
            throw new IllegalArgumentException("corridor needs its geography, points and one cost per leg");
        cumulative = new double[points.size()];
        for (int n = 0; n < costs.size(); n++) {
            double cost = costs.get(n);
            if (!Double.isFinite(cost) || cost <= 0 || points.get(n).equals(points.get(n + 1)))
                throw new IllegalArgumentException("corridor has an invalid leg");
            cumulative[n + 1] = cumulative[n] + cost;
            if (!Double.isFinite(cumulative[n + 1])) throw new IllegalArgumentException("corridor cost overflow");
        }
        hash = Objects.hash(geography, this.points, this.costs);
    }
    public String geography() { return geography; }
    public List<Point> points() { return points; }
    /** Equivalent distance: ordinary pace converts this work to elapsed game ticks. */
    public List<Double> costs() { return costs; }
    public double totalCost() { return cumulative[cumulative.length - 1]; }
    public int legAt(double work) {
        if (!Double.isFinite(work) || work < 0) throw new IllegalArgumentException("invalid corridor progress");
        int index = Arrays.binarySearch(cumulative, Math.min(work, totalCost()));
        return index >= 0 ? index : -index - 2;
    }
    public Point pointAt(double work) {
        int index = legAt(work);
        return index == points.size() - 1 ? points.getLast()
                : points.get(index).between(points.get(index + 1), (work - cumulative[index]) / costs.get(index));
    }
    public double distance() {
        double result = 0;
        for (int n = 1; n < points.size(); n++) result += points.get(n - 1).distance(points.get(n));
        return result;
    }
    @Override public int hashCode() { return hash; }
    @Override public boolean equals(Object other) {
        return this == other || other instanceof TravelCorridor corridor && hash == corridor.hash
                && geography.equals(corridor.geography) && points.equals(corridor.points) && costs.equals(corridor.costs);
    }
}
