package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import java.util.*;

/** Current producer-owned pursuit of an exact finite source request. A real
 * productive job or preparation is evidence of continuation, not inventory,
 * permission to spend, or a guarantee that its whole quota will succeed.
 * Absence is unknown; it is not a synthesized producer refusal. */
public record SourceProductionPursuit(SourceProductionRequest.Use source, long quantity,
        Optional<ActorExecutionId> execution, Optional<SourceProductionRequest.Use> actualUse,
        Optional<OwnerWait> preparation, String phase) {
    public SourceProductionPursuit(SourceProductionRequest request, Optional<ActorExecutionId> execution,
            Optional<SourceProductionRequest.Use> actualUse, Optional<OwnerWait> preparation) {
        this(request.use(), request.quantity(), execution, actualUse, preparation, execution.isPresent() ? "ACTIVE" : "PREPARING");
    }
    public SourceProductionPursuit(SourceProductionRequest request, Optional<ActorExecutionId> execution,
            Optional<SourceProductionRequest.Use> actualUse, Optional<OwnerWait> preparation, String phase) {
        this(request.use(), request.quantity(), execution, actualUse, preparation, phase);
    }
    public SourceProductionPursuit {
        Objects.requireNonNull(phase);
        if (phase.isBlank()) throw new IllegalArgumentException("missing source pursuit phase");
        Objects.requireNonNull(source); Objects.requireNonNull(execution); Objects.requireNonNull(actualUse); Objects.requireNonNull(preparation);
        if (quantity < 1 || execution.isPresent() == preparation.isPresent() || execution.isPresent() != actualUse.isPresent()
                || actualUse.filter(use -> !use.producer().equals(source.producer())).isPresent())
            throw new IllegalArgumentException("source pursuit requires one actual producer continuation");
    }
    /** Keep observation deduplication independent of the potentially large
     * quoted source witness and navigation request images. */
    @Override public int hashCode() {
        return Objects.hash(source, quantity, execution, actualUse, phase, resultKey());
    }
    public String resultKey() {
        if (execution.isPresent()) return execution.orElseThrow().toString();
        var dependency = preparation.orElseThrow().dependency();
        return switch (dependency) {
            case OwnerCalculationDependency calculation -> calculation.resultKey();
            case OwnerCalculationPartDependency part -> part.resultKey();
            case OwnerNavigationDependency navigation -> navigation.calculation().resultKey() + "/inputs";
            case OwnerReplyDependency reply -> reply.resultKey();
            case OwnerVersionDependency publications -> "publication:" + versionKey(publications);
            case OwnerReviewDependency review -> "review:" + preparation.orElseThrow().reason() + ":" + versionKey(review.publications())
                    + "/at:" + (review.deadline().isPresent() ? review.deadline().getAsLong() : "publication");
            default -> throw new IllegalStateException("source preparation must identify its actual continuation");
        };
    }
    private static String versionKey(OwnerVersionDependency publications) {
        return publications.observed().entrySet().stream().sorted(Comparator.comparing(entry -> entry.getKey().toString()))
                .map(entry -> entry.getKey() + "@" + entry.getValue()).collect(java.util.stream.Collectors.joining(","));
    }

}
