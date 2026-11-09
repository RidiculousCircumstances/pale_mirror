package io.farfrontier.palemirror.frontier.v3.worldgen;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Bounded generator-only shortlist. Samples are estimates, never observed land or route authority. */
public final class NaturalTerrainSearch {
    public record Point(int x, int z) { }
    public record Biome(String id, boolean water, boolean agriculturalCandidate) {
        public Biome { Objects.requireNonNull(id); if (id.isBlank()) throw new IllegalArgumentException("missing biome identity"); }
    }
    public interface Source {
        Biome biome(int x, int z);
        /** First air above the generator's ocean-floor density, before features and structures. */
        int firstAir(int x, int z);
        int seaLevel();
    }
    public record Policy(int radius, int coarseStep, int patchRadius, int patchStep,
                         int heightCandidates, int refinedCandidates, int maximumStepRise,
                         int minimumDryPercent, int minimumAgriculturalPercent,
                         int biomeBudget, int heightBudget, int results, int separation, int minimumConnectedPercent) {
        public Policy(int radius,int coarseStep,int patchRadius,int patchStep,int heightCandidates,int refinedCandidates,
                int maximumStepRise,int minimumDryPercent,int minimumAgriculturalPercent,int biomeBudget,int heightBudget,
                int results,int separation) {
            this(radius,coarseStep,patchRadius,patchStep,heightCandidates,refinedCandidates,maximumStepRise,minimumDryPercent,
                    minimumAgriculturalPercent,biomeBudget,heightBudget,results,separation,0);
        }
        public Policy {
            if (minimumConnectedPercent<0 || minimumConnectedPercent>100 || radius < 1 || radius > 16_384 || coarseStep < 16 || coarseStep > radius
                    || patchRadius < 16 || patchRadius > 512 || patchStep < 1 || patchStep > patchRadius
                    || patchRadius % patchStep != 0 || heightCandidates < 1 || heightCandidates > 128
                    || refinedCandidates < 1 || refinedCandidates > heightCandidates
                    || maximumStepRise < 0 || maximumStepRise > 16 || minimumDryPercent < 1 || minimumDryPercent > 100
                    || minimumAgriculturalPercent < 0 || minimumAgriculturalPercent > 100
                    || biomeBudget < 1 || biomeBudget > 131_072 || heightBudget < 1 || heightBudget > 65_536
                    || results < 1 || results > 32 || separation < 1 || separation > radius * 2)
                throw new IllegalArgumentException("invalid bounded natural terrain search policy");
            long side = 2L * (radius / coarseStep) + 1;
            if (side * side > biomeBudget) throw new IllegalArgumentException("coarse grid exceeds biome budget");
        }
        public static Policy initialSlice() {
            // A real approved river-side town occupies part of its wider agricultural patch.
            // These are shortlist floors; exact fabric, ingress and land admission remain mandatory.
            return new Policy(4096, 256, 192, 16, 64, 12, 2, 80, 30, 16_384, 8192, 6, 512,60);
        }
    }
    public record Candidate(Point center, String biome, int minimumY, int maximumY,
                            int dryPercent, int agriculturalPercent, int largestGentleComponent,
                            int sampledCells, int nearestWaterSampleDistance) {
        public Candidate { Objects.requireNonNull(center); Objects.requireNonNull(biome); }
        /** Sample connectivity, not the number of cultivable Minecraft blocks. */
        public int connectedPercent() { return largestGentleComponent * 100 / sampledCells; }
        public int relief() { return maximumY - minimumY; }
    }
    public enum Completion { COMPLETE, BUDGET_EXHAUSTED }
    public enum Rejection { INSUFFICIENT_DRY_LAND, INSUFFICIENT_AGRICULTURAL_LAND, FRAGMENTED_GENTLE_LAND }
    public record Assessment(Candidate candidate,List<Rejection> rejections) {
        public Assessment {Objects.requireNonNull(candidate);rejections=List.copyOf(rejections);}
    }
    public record Result(Completion completion, List<Candidate> candidates, int biomeProbes, int heightProbes,
                         int coarseCandidates, int refinedCandidates,List<Assessment> assessments) {
        public Result { candidates = List.copyOf(candidates);assessments=List.copyOf(assessments); }
    }
    private record Coarse(Point point, Biome biome, int relief) { }
    private static final Comparator<Candidate> ORDER = Comparator
            .comparingInt(Candidate::connectedPercent).reversed()
            .thenComparing(Comparator.comparingInt(Candidate::agriculturalPercent).reversed())
            .thenComparingInt(Candidate::relief)
            .thenComparingInt(Candidate::nearestWaterSampleDistance)
            .thenComparingInt(c -> c.center().x()).thenComparingInt(c -> c.center().z());

    public static Result search(Point origin, Policy policy, Source source, BooleanSupplier cancelled) {
        Objects.requireNonNull(origin); Objects.requireNonNull(policy); Objects.requireNonNull(source);
        var probes = new Probes(policy, source, cancelled);
        var coarse = new ArrayList<Coarse>(); var refined = new ArrayList<Candidate>();
        var assessments=new ArrayList<Assessment>();
        int examined = 0, refinedCount = 0;
        try {
            var points = new ArrayList<Point>(); int count = policy.radius() / policy.coarseStep();
            for (int x = -count; x <= count; x++) for (int z = -count; z <= count; z++)
                points.add(new Point(Math.addExact(origin.x(), x * policy.coarseStep()), Math.addExact(origin.z(), z * policy.coarseStep())));
            points.sort(Comparator.comparingLong((Point p) -> distanceSquared(p, origin)).thenComparingInt(Point::x).thenComparingInt(Point::z));
            // Biome-only ranking samples the whole finite window before any expensive column query.
            var eligible = new ArrayList<Point>();
            for (var p : points) { var b = probes.biome(p); if (!b.water() && b.agriculturalCandidate()) eligible.add(p); }
            // Spread expensive probes across the biome-approved window rather than
            // exhausting them around spawn. Farthest-first has stable coordinate ties.
            var chosen = new ArrayList<Point>();
            while (!eligible.isEmpty() && chosen.size() < policy.heightCandidates()) {
                Point next = chosen.isEmpty() ? eligible.getFirst() : eligible.stream().max(Comparator
                        .comparingLong((Point p) -> chosen.stream().mapToLong(q -> distanceSquared(p, q)).min().orElseThrow())
                        .thenComparingInt(p -> -p.x()).thenComparingInt(p -> -p.z())).orElseThrow();
                chosen.add(next); eligible.remove(next);
            }
            for (var p : chosen) {
                examined++;
                int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE, dry = 0;
                for (int dx : new int[]{-policy.patchRadius(), 0, policy.patchRadius()})
                    for (int dz : new int[]{-policy.patchRadius(), 0, policy.patchRadius()}) {
                        var q = offset(p, dx, dz); int y = probes.height(q);
                        if (!probes.biome(q).water() && y >= source.seaLevel()) { dry++; min = Math.min(min, y); max = Math.max(max, y); }
                    }
                if (dry >= 7) coarse.add(new Coarse(p, probes.biome(p), max - min));
            }
            var refinedCenters = new ArrayList<Point>();
            while (!coarse.isEmpty() && refinedCount < policy.refinedCandidates()) {
                var c = coarse.stream().min(Comparator.comparingInt(Coarse::relief)
                        .thenComparingLong(value -> refinedCenters.isEmpty() ? distanceSquared(value.point(), origin)
                                : -refinedCenters.stream().mapToLong(other -> distanceSquared(value.point(), other)).min().orElseThrow())
                        .thenComparingInt(value -> value.point().x()).thenComparingInt(value -> value.point().z())).orElseThrow();
                coarse.remove(c);
                if (refinedCenters.stream().anyMatch(other -> distanceSquared(c.point(), other) < (long) policy.separation() * policy.separation())) continue;
                refinedCenters.add(c.point()); refinedCount++;
                var candidate = refine(c, policy, probes);
                var reasons=new ArrayList<Rejection>();
                if(candidate.dryPercent()<policy.minimumDryPercent())reasons.add(Rejection.INSUFFICIENT_DRY_LAND);
                if(candidate.agriculturalPercent()<policy.minimumAgriculturalPercent())reasons.add(Rejection.INSUFFICIENT_AGRICULTURAL_LAND);
                if(candidate.connectedPercent()<policy.minimumConnectedPercent())reasons.add(Rejection.FRAGMENTED_GENTLE_LAND);
                assessments.add(new Assessment(candidate,reasons));
                if(reasons.isEmpty())refined.add(candidate);
            }
            return result(Completion.COMPLETE, refined, probes, Math.min(examined, policy.heightCandidates()), refinedCount,assessments);
        } catch (BudgetExceeded exhausted) {
            return result(Completion.BUDGET_EXHAUSTED, refined, probes, Math.min(examined, policy.heightCandidates()), refinedCount,assessments);
        }
    }
    private static Result result(Completion completion, List<Candidate> candidates, Probes probes, int coarse, int refined,List<Assessment> assessments) {
        candidates.sort(ORDER); var selected = new ArrayList<Candidate>();
        for (var c : candidates) {
            if (selected.size() == probes.policy.results()) break;
            if (selected.stream().allMatch(other -> distanceSquared(c.center(), other.center()) >= (long) probes.policy.separation() * probes.policy.separation()))
                selected.add(c);
        }
        return new Result(completion, selected, probes.biomes.size(), probes.heights.size(), coarse, refined,assessments);
    }
    private static Candidate refine(Coarse coarse, Policy p, Probes probes) {
        int side = 2 * (p.patchRadius() / p.patchStep()) + 1, size = side * side;
        int[] heights = new int[size]; boolean[] suitable = new boolean[size];
        int dry = 0, agriculture = 0, min = Integer.MAX_VALUE, max = Integer.MIN_VALUE, water = Integer.MAX_VALUE;
        for (int z = 0; z < side; z++) for (int x = 0; x < side; x++) {
            int dx = x * p.patchStep() - p.patchRadius(), dz = z * p.patchStep() - p.patchRadius();
            var point = offset(coarse.point(), dx, dz); var biome = probes.biome(point);
            int y = probes.height(point); heights[x * side + z] = y;
            boolean isDry = !biome.water() && y >= probes.source.seaLevel();
            if (isDry) dry++; else water = Math.min(water, (int) Math.ceil(Math.sqrt((long) dx * dx + (long) dz * dz)));
            boolean farm = isDry && biome.agriculturalCandidate(); if (farm) agriculture++;
            // A biome boundary changes the crop hint, not the continuity of dry terrain.
            suitable[x * side + z] = isDry; min = Math.min(min, y); max = Math.max(max, y);
        }
        int largest = 0; boolean[] visited = new boolean[size]; int[] queue = new int[size];
        for (int cell = 0; cell < size; cell++) if (suitable[cell] && !visited[cell]) {
            int head = 0, tail = 1; queue[0] = cell; visited[cell] = true;
            while (head < tail) {
                int current = queue[head++], x = current / side, z = current % side;
                for (int next : new int[]{x > 0 ? current - side : -1, x + 1 < side ? current + side : -1,
                        z > 0 ? current - 1 : -1, z + 1 < side ? current + 1 : -1}) {
                    if (next < 0 || !suitable[next] || visited[next] || Math.abs((long) heights[current] - heights[next]) > p.maximumStepRise()) continue;
                    visited[next] = true; queue[tail++] = next;
                }
            }
            largest = Math.max(largest, tail);
        }
        return new Candidate(coarse.point(), coarse.biome().id(), min, max, dry * 100 / size,
                agriculture * 100 / size, largest, size, water);
    }
    private static Point offset(Point p, int x, int z) { return new Point(Math.addExact(p.x(), x), Math.addExact(p.z(), z)); }
    private static long distanceSquared(Point a, Point b) { long x = (long) a.x() - b.x(), z = (long) a.z() - b.z(); return Math.addExact(Math.multiplyExact(x, x), Math.multiplyExact(z, z)); }
    private static final class BudgetExceeded extends RuntimeException { private BudgetExceeded() { super(null, null, false, false); } }
    private static final class Probes {
        final Policy policy; final Source source; final BooleanSupplier cancelled;
        final Map<Point, Biome> biomes = new HashMap<>(); final Map<Point, Integer> heights = new HashMap<>();
        Probes(Policy policy, Source source, BooleanSupplier cancelled) { this.policy = policy; this.source = source; this.cancelled = Objects.requireNonNull(cancelled); }
        void check() { if (cancelled.getAsBoolean()) throw new java.util.concurrent.CancellationException("terrain search cancelled"); }
        Biome biome(Point p) {
            check(); if (biomes.containsKey(p)) return biomes.get(p);
            if (biomes.size() == policy.biomeBudget()) throw new BudgetExceeded();
            var value = Objects.requireNonNull(source.biome(p.x(), p.z())); biomes.put(p, value); return value;
        }
        int height(Point p) { check(); if (heights.containsKey(p)) return heights.get(p); if (heights.size() == policy.heightBudget()) throw new BudgetExceeded(); int value = source.firstAir(p.x(), p.z()); heights.put(p, value); return value; }
    }
    private NaturalTerrainSearch() { }
}
