package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.concurrent.atomic.AtomicLong;

/** Volatile execution identities shared by calculation envelopes and tracing.
 * Allocation is independent of recording; nothing is persisted or registered. */
final class FrontierV3ExecutionIds {
    static final String PROCESS = ProcessHandle.current().pid() + "/"
            + java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime();
    private static final AtomicLong IDS = new AtomicLong();
    private FrontierV3ExecutionIds() { }
    static long next() { return IDS.incrementAndGet(); }
}
