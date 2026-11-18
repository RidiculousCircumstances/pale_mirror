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
    private record Wait(List<PedestrianRouteRequest> requests, PedestrianCalculationMemory reads) { }
    private final Map<Key, Wait> waits = new LinkedHashMap<>();
    private final Set<Key> ready = new LinkedHashSet<>();
    private final Map<PedestrianDemandKey, Set<Key>> subscribers = new HashMap<>();
    private static final int MAX_WAITERS = io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_ACTORS * 4;
    public PedestrianCalculationMemory reads(Key key) {
        var wait=waits.get(key); return wait==null?PedestrianCalculationMemory.empty():wait.reads();
    }
    public void retain(Key key, PedestrianRoutePlanning.Prepared<?> step) {
        Objects.requireNonNull(key); Objects.requireNonNull(step);
        if(!waits.containsKey(key) && waits.size()>=MAX_WAITERS)throw new IllegalStateException("native preparation wait bound exceeded");
        var reads=step.update().applyTo(reads(key));
        var previous = waits.get(key);
        if (previous != null) unsubscribe(key, previous);
        var next = new Wait(List.copyOf(step.observation().requests()), reads);
        waits.put(key, next); ready.remove(key);
        for (var request : next.requests()) subscribers.computeIfAbsent(PedestrianDemandKey.of(request), ignored -> new LinkedHashSet<>()).add(key);
    }
    public void changed(List<PedestrianPlanningChange> changes,
            Function<PedestrianRouteRequest,Optional<PedestrianCalculationMemory.Read>> facts) {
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
                waits.put(key, new Wait(wait.requests(), reads)); ready.add(key);
            }
        }
    }
    private void unsubscribe(Key key, Wait wait) {
        for (var request : wait.requests()) {
            var demand = PedestrianDemandKey.of(request); var keys = subscribers.get(demand);
            if (keys != null) { keys.remove(key); if (keys.isEmpty()) subscribers.remove(demand); }
        }
    }
    public Set<PedestrianDemandKey> retainedKeys() {
        var keys=new HashSet<PedestrianDemandKey>();
        for(var wait:waits.values())for(var request:wait.requests())
            if(wait.reads().find(request).isEmpty())keys.add(PedestrianDemandKey.of(request));
        return Set.copyOf(keys);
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
    public void clear() { waits.clear(); ready.clear(); subscribers.clear(); }
}
