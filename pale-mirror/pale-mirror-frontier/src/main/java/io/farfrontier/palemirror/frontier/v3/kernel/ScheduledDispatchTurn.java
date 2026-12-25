package io.farfrontier.palemirror.frontier.v3.kernel;

/** Host dispatch scope only; closing publishes admitted immutable calculations,
 * never events or canonical state. No checked close failure or I/O is permitted. */
@FunctionalInterface
public interface ScheduledDispatchTurn extends AutoCloseable {
    @Override void close();
}
