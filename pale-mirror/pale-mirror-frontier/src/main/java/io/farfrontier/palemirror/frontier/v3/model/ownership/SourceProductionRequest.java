package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ImmutableSnapshotView;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Accepted finite output intention. Resource admission and physical progress
 * remain with the source, worker, tool and stock owners. */
public record SourceProductionRequest(SubjectId id, ProductionSourceWitness witness, long quantity) {
    public SourceProductionRequest {
        Objects.requireNonNull(id); Objects.requireNonNull(witness);
        if (quantity < 1 || quantity > witness.capacity()) throw new IllegalArgumentException("invalid selected source quantity");
    }
    public record Use(SubjectId id, CanonicalOwnerId producer, String process, long capturedAtTick) {
        public Use { Objects.requireNonNull(id); Objects.requireNonNull(producer); Objects.requireNonNull(process); }
    }
    public Use use() { return new Use(id, witness.producer(), witness.process(), witness.capturedAtTick()); }
    /** Excludes identity/capture-clock churn; used to admit a genuinely changed
     * source alternative while a broader optional forecast is still running. */
    public boolean sameWorkAs(SourceProductionRequest other) {
        if (quantity != other.quantity) return false;
        return switch (witness) {
            case MiningProductionWitness mining -> other.witness() instanceof MiningProductionWitness next && mining.sameWorkAs(next);
            case CultivationProductionWitness crop -> other.witness() instanceof CultivationProductionWitness next && crop.sameWorkAs(next);
            case TimberProductionWitness timber -> other.witness() instanceof TimberProductionWitness next
                    && timber.producer().equals(next.producer()) && timber.process().equals(next.process()) && timber.item().equals(next.item())
                    && timber.worker().equals(next.worker()) && timber.tool().equals(next.tool())
                    && timber.workKind().equals(next.workKind()) && timber.workSpeedPermille() == next.workSpeedPermille()
                    && timber.prefix(quantity).stream().map(visit -> List.of(visit.source(), visit.producedBefore(), visit.quantity(), visit.workTicks(), visit.continuation())).toList()
                        .equals(next.prefix(quantity).stream().map(visit -> List.of(visit.source(), visit.producedBefore(), visit.quantity(), visit.workTicks(), visit.continuation())).toList());
        };
    }
    public static SourceProductionRequest selected(ProductionSourceWitness witness, long quantity) {
        return new SourceProductionRequest(IDENTITIES.get(witness, "source-work", () -> identify(witness)), witness, quantity);
    }
    /** A captured alternative is immutable, while every projection of a plan names it again. */
    private static final ImmutableSnapshotView<String, SubjectId> IDENTITIES = new ImmutableSnapshotView<>(256, 1);
    private static SubjectId identify(ProductionSourceWitness witness) {
        return new SubjectId("source-work:" + UUID.nameUUIDFromBytes(witness.identity().getBytes(StandardCharsets.UTF_8)));
    }
    public static List<SourceProductionRequest> select(Map<String, ProductionSourceWitness> witnesses,
            Set<String> sources, List<ProductionChainAllocation.PlannedProcess> chain) {
        var result = new ArrayList<SourceProductionRequest>();
        var available = new HashMap<String, Long>();
        for (var process : chain) {
            if (!sources.contains(process.process())) continue;
            var witness = witnesses.get(process.process());
            if (witness == null || !witness.process().equals(process.process()))
                throw new IllegalArgumentException("unconfirmed source cannot enter execution");
            long limit = available.getOrDefault(process.process(), witness.capacity());
            if (process.batches() > limit) throw new IllegalArgumentException("source selection exceeded its shared quota");
            available.put(process.process(), limit - process.batches());
            if (!process.product().equals(witness.item())) throw new IllegalArgumentException("source selection changed its product");
            result.add(selected(witness, process.batches()));
        }
        return List.copyOf(result);
    }
}
