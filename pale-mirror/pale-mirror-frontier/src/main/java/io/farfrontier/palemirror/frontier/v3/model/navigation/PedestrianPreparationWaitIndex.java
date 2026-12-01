package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import java.util.*;
import java.util.function.Function;

/** Derived subscriptions for unfinished non-scheduled preparation. No domain action or clock. */
public final class PedestrianPreparationWaitIndex {
    public record Key(ScheduledExecutionOwner owner, CommandId command) {
        public Key { Objects.requireNonNull(owner); Objects.requireNonNull(command); }
    }
    private record Wait(List<PedestrianRouteRequest> requests, PedestrianCalculationMemory reads,
                        Set<PedestrianDemandKey> pending) {
        Wait(List<PedestrianRouteRequest> requests, PedestrianCalculationMemory reads) {
            this(requests, reads, pending(requests, reads));
        }
        private static Set<PedestrianDemandKey> pending(List<PedestrianRouteRequest> requests, PedestrianCalculationMemory reads) {
            var result = new HashSet<PedestrianDemandKey>();
            for (var request : requests) if (reads.find(request).isEmpty()) result.add(PedestrianDemandKey.of(request));
            return Set.copyOf(result);
        }
    }
    private final Map<Key, Wait> waits = new LinkedHashMap<>();
    private final Set<Key> ready = new LinkedHashSet<>();
    private final Map<PedestrianDemandKey, Set<Key>> subscribers = new HashMap<>();
    // Derived delivery retention changes only when a wait or its reads change.
    // Do not revalidate every wait's immutable geometry on every native turn.
    // Keep pending membership in subscription order so fairness can select an
    // owner directly, without walking consumers that already received a read.
    private final Map<PedestrianDemandKey, LinkedHashSet<Key>> pendingSubscribers = new HashMap<>();
    private Set<PedestrianDemandKey> retainedSnapshot = Set.of();
    private Map<PedestrianDemandKey, ScheduledExecutionOwner> ownerSnapshot = Map.of();
    private static final int MAX_WAITERS = io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_ACTORS * 4;
    public PedestrianCalculationMemory reads(Key key) {
        var wait=waits.get(key); return wait==null?PedestrianCalculationMemory.empty():wait.reads();
    }
    /** Returns dependencies abandoned by this replacement that no other pending
     * consumer needs. The runtime owns cancellation of those calculations. */
    public List<PedestrianRouteRequest> retain(Key key, PedestrianRoutePlanning.Prepared<?> step) {
        Objects.requireNonNull(key); Objects.requireNonNull(step);
        if(!waits.containsKey(key) && waits.size()>=MAX_WAITERS)throw new IllegalStateException("native preparation wait bound exceeded");
        var reads=step.update().applyTo(reads(key));
        var previous = waits.get(key);
        if (previous != null) unsubscribe(key, previous);
        var next = new Wait(List.copyOf(step.observation().requests()), reads);
        waits.put(key, next); ready.remove(key);
        retainPending(key, next.pending());
        for (var request : next.requests()) subscribers.computeIfAbsent(PedestrianDemandKey.of(request), ignored -> new LinkedHashSet<>()).add(key);
        if (previous == null) return List.of();
        var retained = retainedKeys();
        return previous.requests().stream().filter(request -> !retained.contains(PedestrianDemandKey.of(request))).toList();
    }
    public Set<Key> changed(List<PedestrianPlanningChange> changes,
            Function<PedestrianRouteRequest,Optional<PedestrianCalculationMemory.Read>> facts) {
        var notified = new LinkedHashSet<Key>();
        var reentered = new HashSet<PedestrianDemandKey>();
        for (var change : changes) {
            var keys = Set.copyOf(subscribers.getOrDefault(PedestrianDemandKey.of(change.request()), Set.of()));
            if (keys.isEmpty()) continue;
            var fact = facts.apply(change.request());
            for (var key : keys) {
                var wait = waits.get(key); var reads = wait.reads();
                if (fact.isPresent()) {
                    try { reads = reads.including(fact.orElseThrow()); }
                    catch (IllegalStateException invalid) { throw new IllegalStateException("pedestrian delivery failed for " + key, invalid); }
                }
                var next = new Wait(wait.requests(), reads);
                // A notification without a new fact must not rotate a shared
                // demand's first owner. Only changed membership needs updating.
                for (var demand : wait.pending()) if (!next.pending().contains(demand)) releasePending(key, demand);
                for (var demand : next.pending()) if (!wait.pending().contains(demand)) {
                    retainPending(key, Set.of(demand)); reentered.add(demand);
                }
                waits.put(key, next);
                if (ready.add(key)) notified.add(key);
            }
        }
        // A newer read can invalidate an older subscriber's proof. Re-entry
        // keeps subscription order, rather than notification iteration order.
        for (var demand : reentered) {
            var pending = pendingSubscribers.get(demand);
            if (pending == null) continue;
            var ordered = new LinkedHashSet<Key>();
            for (var key : subscribers.get(demand)) if (pending.contains(key)) ordered.add(key);
            pendingSubscribers.put(demand, ordered);
        }
        return notified;
    }
    private void unsubscribe(Key key, Wait wait) {
        for (var demand : wait.pending()) releasePending(key, demand);
        for (var request : wait.requests()) {
            var demand = PedestrianDemandKey.of(request); var keys = subscribers.get(demand);
            if (keys != null) { keys.remove(key); if (keys.isEmpty()) subscribers.remove(demand); }
        }
    }
    public Set<PedestrianDemandKey> retainedKeys() {
        if (retainedSnapshot == null) retainedSnapshot = Set.copyOf(pendingSubscribers.keySet());
        return retainedSnapshot;
    }
    /** Immutable scheduling facts; captured on the native owner, then safe to
     * retain on calculation threads. Rebuild only after membership changes. */
    public Map<PedestrianDemandKey, ScheduledExecutionOwner> pendingOwners() {
        if (ownerSnapshot == null) {
            var image = new HashMap<PedestrianDemandKey, ScheduledExecutionOwner>();
            pendingSubscribers.forEach((demand, keys) -> image.put(demand, keys.getFirst().owner()));
            ownerSnapshot = Map.copyOf(image);
        }
        return ownerSnapshot;
    }
    private void retainPending(Key key, Set<PedestrianDemandKey> demands) {
        for (var demand : demands) {
            var keys = pendingSubscribers.get(demand);
            if (keys == null) {
                keys = new LinkedHashSet<>(); pendingSubscribers.put(demand, keys); retainedSnapshot = null;
            }
            if (keys.add(key)) ownerSnapshot = null;
        }
    }
    private void releasePending(Key key, PedestrianDemandKey demand) {
        var keys = Objects.requireNonNull(pendingSubscribers.get(demand));
        keys.remove(key); ownerSnapshot = null;
        if (keys.isEmpty()) { pendingSubscribers.remove(demand); retainedSnapshot = null; }
    }
    /** Consumers that still lack a read for this exact demand. */
    public ScheduledExecutionOwner firstPendingOwner(PedestrianDemandKey demand) {
        var keys = pendingSubscribers.get(demand);
        return keys == null ? null : keys.getFirst().owner();
    }
    public List<Key> pendingConsumers(PedestrianDemandKey demand) {
        var keys = pendingSubscribers.get(demand);
        return keys == null ? List.of() : List.copyOf(keys);
    }
    public boolean ready(Key key) { return ready.contains(key); }
    /** Passive inspection of the exact retained dependencies; never acquires work. */
    public List<PedestrianRouteRequest> requests(Key key) {
        var wait = waits.get(key); return wait == null ? List.of() : wait.requests();
    }
    public boolean contains(Key key) { return waits.containsKey(key); }
    public List<PedestrianRouteRequest> remove(Key key) {
        ready.remove(key); var wait = waits.remove(key); if (wait != null) unsubscribe(key, wait); return wait == null ? List.of() : wait.requests();
    }
    public void clear() { waits.clear(); ready.clear(); subscribers.clear(); pendingSubscribers.clear(); retainedSnapshot = Set.of(); ownerSnapshot = Map.of(); }
}
