package io.farfrontier.palemirror.internal.frontier.v3;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

/** CPU service excludes time descheduled by the OS, route waits and WAL waits.
 * Wall time remains a separate latency metric; it is never silently billed as CPU. */
final class FrontierV3CpuTime {
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    static {
        if (!THREADS.isCurrentThreadCpuTimeSupported())
            throw new IllegalStateException("CPU-time scheduling requires current-thread CPU accounting");
        if (!THREADS.isThreadCpuTimeEnabled()) THREADS.setThreadCpuTimeEnabled(true);
    }
    static long read() {
        long value = THREADS.getCurrentThreadCpuTime();
        if (value < 0) throw new IllegalStateException("current-thread CPU accounting became unavailable");
        return value;
    }
    private FrontierV3CpuTime() { }
}
