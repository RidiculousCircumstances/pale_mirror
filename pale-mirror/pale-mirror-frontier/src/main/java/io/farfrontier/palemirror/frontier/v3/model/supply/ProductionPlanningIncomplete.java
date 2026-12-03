package io.farfrontier.palemirror.frontier.v3.model.supply;

/** Search yielded no usable witness. Retain the current accepted plan and retry;
 * this is not a proved material, capacity or market shortage. */
public final class ProductionPlanningIncomplete extends RuntimeException {
    public ProductionPlanningIncomplete(String message) { super(message); }
}
