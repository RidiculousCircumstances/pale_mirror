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
    private static final int MAX_WAITERS = 64;
    public PedestrianCalculationMemory reads(Key key) {
        var wait=waits.get(key); return wait==null?PedestrianCalculationMemory.empty():wait.reads();
    }
    public void retain(Key key, PedestrianRoutePlanning.Prepared<?> step) {
        Objects.requireNonNull(key); Objects.requireNonNull(step);
        if(!waits.containsKey(key) && waits.size()>=MAX_WAITERS)throw new IllegalStateException("native preparation wait bound exceeded");
        var reads=step.update().applyTo(reads(key));
        waits.put(key,new Wait(List.copyOf(step.observation().requests()),reads)); ready.remove(key);
    }
    public void changed(List<PedestrianPlanningChange> changes,
            Function<PedestrianRouteRequest,Optional<PedestrianCalculationMemory.Read>> facts) {
        for(var change:changes)for(var entry:List.copyOf(waits.entrySet())) {
            var wait=entry.getValue();
            if(wait.requests().stream().noneMatch(request->request.sameDemand(change.request())))continue;
            var reads=wait.reads();var fact=facts.apply(change.request());
            if(fact.isPresent())reads=reads.including(fact.orElseThrow());
            waits.put(entry.getKey(),new Wait(wait.requests(),reads));ready.add(entry.getKey());
        }
    }
    public Set<PedestrianDemandKey> retainedKeys() {
        var keys=new HashSet<PedestrianDemandKey>();
        for(var wait:waits.values())for(var request:wait.requests())
            if(wait.reads().find(request).isEmpty())keys.add(PedestrianDemandKey.of(request));
        return Set.copyOf(keys);
    }
    public boolean ready(Key key) { return ready.contains(key); }
    public boolean contains(Key key) { return waits.containsKey(key); }
    public List<PedestrianRouteRequest> remove(Key key) {
        ready.remove(key);var wait=waits.remove(key);return wait==null?List.of():wait.requests();
    }
    public void clear() { waits.clear();ready.clear(); }
}
