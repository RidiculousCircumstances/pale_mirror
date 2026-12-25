package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.ToLongFunction;

/** Non-authoritative queue measurements, grouped by registered home. Access
 * is confined to the server thread; the caller's live queue may be concurrently
 * published into. Taking a key records service, not a completed physical effect. */
final class FrontierV3ReadyPressureDiagnostic {
    private final Map<String, Service> services = new TreeMap<>();

    void taken(String home, long signalled, long taken) {
        services.computeIfAbsent(home, unused -> new Service()).record(signalled, taken);
    }

    <Entry> Map<String, Object> snapshot(Iterable<Entry> pending, Function<Entry, String> home,
            Function<Entry, String> key, ToLongFunction<Entry> signalled, long now) {
        var cuts = new TreeMap<String, Cut>();
        services.forEach((id, service) -> cuts.put(id, new Cut(service)));
        for (var entry : pending) {
            var id = home.apply(entry);
            var cut = cuts.computeIfAbsent(id, unused -> new Cut(null));
            cut.add(key.apply(entry), signalled.applyAsLong(entry));
        }
        var result = new TreeMap<String, Object>();
        cuts.forEach((id, cut) -> result.put(id, cut.facts(now)));
        return Map.copyOf(result);
    }

    private static final class Service {
        private long taken, totalWait, maxWait, firstSignal, firstService, lastService;
        private void record(long signal, long service) {
            if (taken == 0) { firstSignal = signal; firstService = service; }
            else firstSignal = Math.min(firstSignal, signal);
            long wait = Math.max(0, service - signal);
            taken++;
            totalWait += wait;
            maxWait = Math.max(maxWait, wait);
            lastService = service;
        }
    }
    private static final class Cut {
        private final Service service;
        private int depth;
        private long oldestSignal;
        private String oldestKey;
        private Cut(Service service) { this.service = service; }
        private void add(String key, long signal) {
            if (depth == 0 || signal < oldestSignal) { oldestSignal = signal; oldestKey = key; }
            depth++;
        }
        private Map<String, Object> facts(long now) {
            var out = new TreeMap<String, Object>();
            out.put("depth", depth);
            out.put("taken", service == null ? 0L : service.taken);
            if (depth > 0) {
                out.put("oldestReadyKey", oldestKey);
                out.put("oldestSignalNanos", oldestSignal);
                out.put("oldestWaitNanos", Math.max(0, now - oldestSignal));
            }
            if (service != null) {
                out.put("firstSignalNanos", depth == 0 ? service.firstSignal : Math.min(service.firstSignal, oldestSignal));
                out.put("firstServiceNanos", service.firstService);
                out.put("lastServiceNanos", service.lastService);
                out.put("meanWaitNanos", service.totalWait / service.taken);
                out.put("maxWaitNanos", service.maxWait);
            } else if (depth > 0) out.put("firstSignalNanos", oldestSignal);
            return out;
        }
    }
}
