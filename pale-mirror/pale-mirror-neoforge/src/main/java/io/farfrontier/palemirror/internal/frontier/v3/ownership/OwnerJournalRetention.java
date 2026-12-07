package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import org.apache.pekko.persistence.typed.javadsl.RetentionCriteria;

/** Owner snapshots are recovery state; journal events before their retained window are not an audit log.
 * All owners use the library's deletion protocol, which retains journal identity/highest sequence.
 * External consumers must use owner publications, not depend on an unbounded event history.
 */
final class OwnerJournalRetention {
    private OwnerJournalRetention() { }
    static RetentionCriteria every(int events) {
        return RetentionCriteria.snapshotEvery(events, 2).withDeleteEventsOnSnapshot();
    }
}
