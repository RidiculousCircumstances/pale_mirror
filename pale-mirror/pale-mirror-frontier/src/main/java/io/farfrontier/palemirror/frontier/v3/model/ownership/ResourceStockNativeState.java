package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Outstanding native quantity effects, within the resource owner. Admission
 * sequence is allocated by this resource owner when admitting a proposal. It
 * prevents replay after acknowledged replies have been removed. It
 * does not fence advancement of another admitted operation. */
public record ResourceStockNativeState(long admitted,Map<Long,Pending> pending,
        Map<Long,ResourceStockNativeChange.Terminal> closed) {
    public static final int MAX_RETAINED=1024;
    public record Pending(ResourceStockNativeChange.Prepared request,Optional<ResourceStockNativeChange.Observed> observed) {
        public Pending {
            Objects.requireNonNull(request);Objects.requireNonNull(observed);
            if(observed.filter(o->!o.request().equals(request)).isPresent())throw new IllegalArgumentException("foreign native resource result");
        }
        public boolean accepts(ResourceStockNativeChange.Observed result) {
            return request.equals(result.request()) && (observed.isEmpty() || observed.equals(Optional.of(result))
                    || observed.filter(prior->prior.outcome()==ResourceStockChange.Outcome.AMBIGUOUS
                        && prior.operation().equals(result.operation()) && prior.nativeTicket().equals(result.nativeTicket())
                        && prior.nativeFingerprint().equals(result.nativeFingerprint())).isPresent());
        }
    }
    public ResourceStockNativeState {
        pending=Map.copyOf(pending);closed=Map.copyOf(closed);
        if(admitted<0 || pending.size()+closed.size()>MAX_RETAINED || !Collections.disjoint(pending.keySet(),closed.keySet()))
            throw new IllegalArgumentException("invalid bounded native resource history");
        for(var entry:pending.entrySet())if(entry.getKey()!=entry.getValue().request().operation().sequence() || entry.getKey()>admitted)
            throw new IllegalArgumentException("native resource continuation lost its admission identity");
        for(var entry:closed.entrySet())if(entry.getKey()!=entry.getValue().request().operation().sequence() || entry.getKey()>admitted)
            throw new IllegalArgumentException("native resource closed reply lost its admission identity");
        var identities=new HashSet<UUID>();
        for(var value:pending.values())if(!identities.add(value.request().intentId()))throw new IllegalArgumentException("duplicate native resource intention");
        for(var value:closed.values())if(!identities.add(value.request().intentId()))throw new IllegalArgumentException("duplicate closed native resource intention");
        var footprint=new HashSet<SubjectId>();
        for(var value:pending.values())for(var account:value.request().effect().accounts())if(!footprint.add(account))
            throw new IllegalArgumentException("native resource effects have competing account footprints");
    }
    public static ResourceStockNativeState fresh(){return new ResourceStockNativeState(0,Map.of(),Map.of());}
    public Optional<ResourceStockNativeChange.Prepared> intention(UUID id) {
        return java.util.stream.Stream.concat(pending.values().stream().map(Pending::request),closed.values().stream().map(c->c.request()))
                .filter(p->p.intentId().equals(id)).findFirst();
    }
    public boolean available(Set<SubjectId> accounts) {
        return pending.values().stream().noneMatch(p->!Collections.disjoint(p.request().effect().accounts(),accounts));
    }
    public boolean accepted(ResourceStockNativeChange change) {
        return switch(change) {
            case ResourceStockNativeChange.Prepared value -> Optional.ofNullable(pending.get(value.operation().sequence())).filter(p->p.request().equals(value)).isPresent()
                    || Optional.ofNullable(closed.get(value.operation().sequence())).filter(c->c.request().equals(value)).isPresent();
            case ResourceStockNativeChange.Observed value -> Optional.ofNullable(pending.get(value.request().operation().sequence())).flatMap(Pending::observed).filter(value::equals).isPresent()
                    || Optional.ofNullable(closed.get(value.request().operation().sequence())).filter(c->c instanceof ResourceStockNativeChange.Closed result && result.observed().equals(value)).isPresent();
            case ResourceStockNativeChange.Closed value -> value.equals(closed.get(value.request().operation().sequence()));
            case ResourceStockNativeChange.UnusedBeforeNative value -> value.equals(closed.get(value.request().operation().sequence()));
            case ResourceStockNativeChange.Acknowledged ignored -> false;
        };
    }
    public ResourceStockNativeState apply(ResourceStockNativeChange change) {
        if(accepted(change))return this;
        var nextPending=new HashMap<>(pending);var nextClosed=new HashMap<>(closed);long next=admitted;
        switch(change) {
            case ResourceStockNativeChange.Prepared value -> {
                if(admitted==Long.MAX_VALUE || value.operation().sequence()!=admitted+1 || pending.size()+closed.size()>=MAX_RETAINED
                        || !available(value.effect().accounts()))throw new IllegalArgumentException("native resource preparation is stale, full or competing");
                next=value.operation().sequence();nextPending.put(next,new Pending(value,Optional.empty()));
            }
            case ResourceStockNativeChange.Observed value -> {
                long key=value.request().operation().sequence();var retained=pending.get(key);
                if(retained==null || !retained.accepts(value))throw new IllegalArgumentException("native resource outcome changed its retained request or receipt");
                nextPending.put(key,new Pending(retained.request(),Optional.of(value)));
            }
            case ResourceStockNativeChange.Closed value -> {
                long key=value.request().operation().sequence();var retained=pending.get(key);
                if(retained==null || !retained.observed().equals(Optional.of(value.observed())))
                    throw new IllegalArgumentException("native resource closure precedes its exact durable result");
                nextPending.remove(key);nextClosed.put(key,value);
            }
            case ResourceStockNativeChange.UnusedBeforeNative value -> {
                long key=value.request().operation().sequence();var retained=pending.get(key);
                if(retained==null || !retained.request().equals(value.request()) || retained.observed().isPresent())
                    throw new IllegalArgumentException("unused native preparation changed its retained intention or acquired an effect");
                nextPending.remove(key);nextClosed.put(key,value);
            }
            case ResourceStockNativeChange.Acknowledged value -> {
                long key=value.closed().request().operation().sequence();
                if(!value.closed().equals(closed.get(key)))throw new IllegalArgumentException("native resource acknowledgement changed its closed reply");
                nextClosed.remove(key);
            }
        }
        return new ResourceStockNativeState(next,nextPending,nextClosed);
    }
}
