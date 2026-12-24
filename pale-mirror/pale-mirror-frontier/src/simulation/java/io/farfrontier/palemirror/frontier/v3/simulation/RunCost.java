package io.farfrontier.palemirror.frontier.v3.simulation;

import java.lang.management.ManagementFactory;
import java.util.*;

/** Host measurements have no path back into the virtual calendar. */
final class RunCost {
    private final java.lang.management.OperatingSystemMXBean host = ManagementFactory.getOperatingSystemMXBean();
    private final long process = cpu();
    private final long openingUptime = ManagementFactory.getRuntimeMXBean().getUptime();
    private final long collected = gcMillis();

    private long cpu() {
        return host instanceof com.sun.management.OperatingSystemMXBean os ? os.getProcessCpuTime() : -1;
    }

    private static long gcMillis() {
        long total = 0;
        for (var pool : ManagementFactory.getGarbageCollectorMXBeans()) {
            long value = pool.getCollectionTime();
            if (value < 0) return -1;
            total += value;
        }
        return total;
    }

    Map<String, Object> read() {
        var runtime = Runtime.getRuntime();
        var result = new TreeMap<String, Object>();
        result.put("logicalProcessors", host.getAvailableProcessors());
        result.put("java", Runtime.version().toString());
        result.put("architecture", host.getArch());
        result.put("os", host.getName());
        result.put("heapLimitBytes", runtime.maxMemory());
        result.put("heapUsedAfterBytes", runtime.totalMemory() - runtime.freeMemory());
        result.put("startupToProbeMillis", openingUptime);
        long now = cpu();
        long gc = gcMillis();
        if (process >= 0 && now >= process) result.put("processCpuNanos", now - process);
        if (collected >= 0 && gc >= collected) result.put("gcMillis", gc - collected);
        return result;
    }
}
