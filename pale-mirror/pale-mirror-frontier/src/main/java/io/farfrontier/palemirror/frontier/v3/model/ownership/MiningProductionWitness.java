package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** The exact finite mining alternative priced by the production solver.
 * Quantities are productive target cuts; outputPerBatch converts them to items. */
public record MiningProductionWitness(CanonicalOwnerId producer, String process, String item, int outputPerBatch,
        long capturedAtTick, Map<String, Long> labourCapacity, Map<Key, Cut> cuts, List<Target> targets,
        List<SupplyPlanner.OutputRelease> releases, FiniteProductionCapacity finite, Optional<String> development) implements ProductionSourceWitness {
    public record Key(SubjectId site, long cell) implements Comparable<Key> {
        public Key { Objects.requireNonNull(site); if (cell < 1) throw new IllegalArgumentException("invalid mining cut"); }
        @Override public int compareTo(Key other) { int siteOrder = site.compareTo(other.site); return siteOrder != 0 ? siteOrder : Long.compare(cell, other.cell); }
    }
    public record Cut(long sourceRevision, BlockExtraction.Definition material, SubjectId tool, int minimumRate,
            long workTicks, long travelTicks, Optional<SourceProductionRequest.Use> continuation) {
        public Cut {
            Objects.requireNonNull(material); Objects.requireNonNull(tool); Objects.requireNonNull(continuation);
            if (sourceRevision < 1 || minimumRate < 1 || workTicks < 0 || travelTicks < 0) throw new IllegalArgumentException("invalid selected mining cut");
        }
    }
    public record Target(Key key, List<Key> required) {
        public Target {
            Objects.requireNonNull(key); required = List.copyOf(required);
            if (required.isEmpty() || required.size() > 4096 || !required.contains(key) || new HashSet<>(required).size() != required.size())
                throw new IllegalArgumentException("mining target lost its prerequisite cuts");
        }
    }
    public MiningProductionWitness {
        Objects.requireNonNull(producer); Objects.requireNonNull(process); Objects.requireNonNull(item); Objects.requireNonNull(finite); Objects.requireNonNull(development);
        labourCapacity = Map.copyOf(labourCapacity); cuts = Map.copyOf(cuts); targets = List.copyOf(targets); releases = List.copyOf(releases);
        if (producer.kind() != CanonicalOwnerId.Kind.EXTRACTION || process.isBlank() || item.isBlank() || outputPerBatch < 1 || outputPerBatch > 64
                || capturedAtTick < 0 || labourCapacity.isEmpty() || labourCapacity.size() > 256 || cuts.isEmpty() || cuts.size() > 4096
                || targets.isEmpty() || targets.size() > 4096 || releases.isEmpty() || releases.size() > 4096
                || finite.maximumRecipes() != targets.size() || releases.getLast().recipes() != targets.size())
            throw new IllegalArgumentException("invalid captured mining alternative");
        var targetIds = new HashSet<Key>();
        if (cuts.values().stream().flatMap(cut -> cut.continuation().stream()).anyMatch(use -> !use.producer().equals(producer)))
            throw new IllegalArgumentException("mining continuation belongs to another producer");
        for (var target : targets) if (!targetIds.add(target.key()) || !cuts.keySet().containsAll(target.required())
                || !cuts.get(target.key()).material().coldOutput().equals(List.of(new BlockExtraction.Output(item, outputPerBatch))))
            throw new IllegalArgumentException("mining output differs from selected target");
    }
    @Override public long capacity() { return targets.size(); }
    /** A release is a complete at-most-64-item contact visit. A partial solver
     * quantity cannot invent an earlier delivery inside that visit. */
    public List<Target> prefix(long quantity) {
        if (quantity < 1 || quantity > capacity()) throw new IllegalArgumentException("mining prefix exceeds capacity");
        int end = releases.stream().filter(release -> release.recipes() >= quantity).findFirst().orElseThrow().recipes();
        return targets.subList(0, end);
    }
    @Override public String identity() { return List.of(producer, process, item, outputPerBatch, capturedAtTick, basis(), releases).toString(); }
    private List<Object> basis() {
        return List.of(new TreeMap<>(labourCapacity), new TreeMap<>(cuts), targets, development,
                finite.requirements().stream().map(value -> List.of(new TreeMap<>(value.available()), value.cumulative())).toList());
    }
    public boolean sameWorkAs(MiningProductionWitness other) {
        return producer.equals(other.producer) && process.equals(other.process) && item.equals(other.item)
                && outputPerBatch == other.outputPerBatch && basis().equals(other.basis());
    }
    public MiningProductionWitness named(String id, FiniteProductionCapacity capacity) {
        return new MiningProductionWitness(producer, id, item, outputPerBatch, capturedAtTick, labourCapacity, cuts, targets, releases, capacity, Optional.of(id));
    }
}
