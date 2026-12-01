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
    private final io.farfrontier.palemirror.frontier.v3.model.WorldBounds envelope;
    public TravelCorridor(String geography, List<Point> points, List<Double> costs) {
        this.geography = Objects.requireNonNull(geography);
        this.points = List.copyOf(points); this.costs = List.copyOf(costs);
        if (geography.isBlank() || points.isEmpty() || points.size() > MAX_POINTS || costs.size() != points.size() - 1)
            throw new IllegalArgumentException("corridor needs its geography, points and one cost per leg");
        int minX = (int) Math.floor(points.stream().mapToDouble(Point::x).min().orElseThrow());
        int minZ = (int) Math.floor(points.stream().mapToDouble(Point::z).min().orElseThrow());
        int maxX = (int) Math.floor(points.stream().mapToDouble(Point::x).max().orElseThrow());
        int maxZ = (int) Math.floor(points.stream().mapToDouble(Point::z).max().orElseThrow());
        envelope = new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(minX, minZ, Math.addExact(Math.subtractExact(maxX, minX), 1), Math.addExact(Math.subtractExact(maxZ, minZ), 1));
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
    public io.farfrontier.palemirror.frontier.v3.model.WorldBounds envelope() { return envelope; }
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
    /** Project a physical pose back onto this advisory polyline; the pose itself is never relocated. */
    public double closestWork(Point point) {
        double bestDistance = Double.POSITIVE_INFINITY, bestWork = 0;
        for (int index = 0; index + 1 < points.size(); index++) {
            var a = points.get(index); var b = points.get(index + 1);
            double dx = b.x() - a.x(), dy = b.y() - a.y(), dz = b.z() - a.z();
            double lengthSquared = dx * dx + dy * dy + dz * dz;
            double fraction = Math.clamp(((point.x() - a.x()) * dx + (point.y() - a.y()) * dy + (point.z() - a.z()) * dz) / lengthSquared, 0, 1);
            double distance = point.distance(a.between(b, fraction));
            if (distance < bestDistance) { bestDistance = distance; bestWork = cumulative[index] + fraction * costs.get(index); }
        }
        return bestWork;
    }
    public Point pointAt(double work) {
        int index = legAt(work);
        return index == points.size() - 1 ? points.getLast()
                : points.get(index).between(points.get(index + 1), (work - cumulative[index]) / costs.get(index));
    }
    /** Stop a forecast before a local refinement boundary, retaining the same geometric prefix and cost. */
    public TravelCorridor prefix(double work) {
        if (!Double.isFinite(work) || work < 0 || work > totalCost()) throw new IllegalArgumentException("invalid corridor prefix");
        if (work == totalCost()) return this;
        int end = legAt(work); var route = new ArrayList<>(points.subList(0, end + 1));
        var weights = new ArrayList<>(costs.subList(0, end));
        if (work > cumulative[end]) { route.add(pointAt(work)); weights.add(work - cumulative[end]); }
        return new TravelCorridor(geography, route, weights);
    }
    /** The remaining forecast, excluding already traversed history. */
    public TravelCorridor suffix(double work) {
        if (!Double.isFinite(work) || work < 0 || work > totalCost()) throw new IllegalArgumentException("invalid corridor suffix");
        if (work == 0) return this;
        int start = legAt(work);
        var route = new ArrayList<Point>(); var weights = new ArrayList<Double>(); route.add(pointAt(work));
        if (start + 1 < points.size()) {
            route.addAll(points.subList(start + 1, points.size()));
            weights.add(cumulative[start + 1] - work); weights.addAll(costs.subList(start + 1, costs.size()));
        }
        return new TravelCorridor(geography, route, weights);
    }
    public TravelCorridor followedBy(TravelCorridor next) {
        if (!geography.equals(next.geography) || !points.getLast().equals(next.points.getFirst()))
            throw new IllegalArgumentException("geographic continuation lost its exact endpoint or policy");
        var joined = new ArrayList<>(points); joined.addAll(next.points.subList(1, next.points.size()));
        var weights = new ArrayList<>(costs); weights.addAll(next.costs);
        return new TravelCorridor(geography, joined, weights);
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
