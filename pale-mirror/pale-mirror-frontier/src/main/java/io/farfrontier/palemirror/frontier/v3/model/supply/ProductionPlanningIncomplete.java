package io.farfrontier.palemirror.frontier.v3.model.supply;

/** No new usable witness. This never proves a global capacity or market bound. */
public final class ProductionPlanningIncomplete extends RuntimeException {
    public enum Reason {
        WORK_LIMIT,
        NO_WITNESS
    }

    private final Reason reason;

    /** Shared invocation/assessment capacity exhaustion retains its existing continuation. */
    public ProductionPlanningIncomplete(String message) {
        this(Reason.WORK_LIMIT, message);
    }

    public ProductionPlanningIncomplete(Reason reason, String message) {
        super(message);
        this.reason = java.util.Objects.requireNonNull(reason);
    }

    public Reason reason() {
        return reason;
    }
}
