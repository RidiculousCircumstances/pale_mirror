package io.farfrontier.palemirror.frontier.v3.kernel;

import java.util.Objects;

/** Host resource arbitration among already runnable actions. This grants no
 * admission, owner authority, freshness, predecessor or WAL-order exemption. */
public interface ScheduledApplicationTurn extends AutoCloseable {
    sealed interface Candidate permits Admission,Prepared { ScheduledAction action(); }
    /** No preparation owner has been admitted yet. The kernel declares this
     * resource explicitly; adapters must not infer an owner from action IDs. */
    record Admission(ScheduledAction action) implements Candidate {
        public Admission { Objects.requireNonNull(action); }
    }
    record Prepared(ScheduledAction action,ScheduledExecutionOwner owner,ScheduledAdviceService service,ScheduledExecutionUrgency urgency) implements Candidate {
        public Prepared { Objects.requireNonNull(action);Objects.requireNonNull(owner);Objects.requireNonNull(service);Objects.requireNonNull(urgency); }
    }
    Candidate selected();
    @Override void close();
    static ScheduledApplicationTurn inline(Candidate selected) {
        Objects.requireNonNull(selected);
        return new ScheduledApplicationTurn() {
            public Candidate selected() { return selected; }
            public void close() { }
        };
    }
}
