package io.farfrontier.palemirror.frontier.v3.kernel;

import java.util.*;

/** Bounded, host-local, EEVDF-inspired service arbitration. No canonical state,
 * clock or threads. Each resource (writer, owner pool, legacy bulkhead) owns its
 * own instance. Callers serialize access and supply measured CPU on return.
 * Selection scans only the bounded admitted heads, never the world directory.
 * A lease reserves one requested slice until its actual cost is known; thus
 * parallel workers cannot repeatedly spend the same apparent service credit. */
public final class CpuServiceScheduler<K> {
    public enum Service {
        COMBAT(8,250_000), ORDINARY(3,750_000), BACKGROUND(1,1_500_000);
        private final int weight;
        private final long slice;
        Service(int weight,long slice) { this.weight=weight;this.slice=slice; }
        public long sliceNanos() { return slice; }
    }
    public record Request<K>(K owner,Service service,int weight) {
        public Request {
            Objects.requireNonNull(owner);Objects.requireNonNull(service);
            if(weight<1 || weight>1024)throw new IllegalArgumentException("owner weight must be 1..1024");
        }
    }
    public record Lease<K>(long sequence,Request<K> request) { }
    public record Snapshot(int retainedAccounts,int outstandingLeases,long slices,long cpuNanos,Map<Service,Long> cpuByService) {
        public Snapshot { cpuByService=Map.copyOf(cpuByService); }
    }
    private record Key<K>(K owner,Service service) { }
    private static final class Account {
        double runtime;
        int weight;
        Account(int weight,double runtime) { this.weight=weight;this.runtime=runtime; }
    }
    private static final class Group {
        double runtime,floor;
        long cpuNanos;
    }
    private final int maximumReady,maximumAccounts;
    private final Map<Key<K>,Account> accounts=new HashMap<>();
    private final EnumMap<Service,Group> groups=new EnumMap<>(Service.class);
    private final Map<Long,Lease<K>> outstanding=new HashMap<>();
    private Set<Key<K>> previous=Set.of();
    private Set<Service> previousGroups=Set.of();
    private double floor;
    private long sequence,slices,cpuNanos;

    public CpuServiceScheduler(int maximumReady,int maximumAccounts) {
        if(maximumReady<1 || maximumAccounts<maximumReady)throw new IllegalArgumentException("invalid scheduler bounds");
        this.maximumReady=maximumReady;this.maximumAccounts=maximumAccounts;
        for(var service:Service.values())groups.put(service,new Group());
    }
    /** One head per owner/service. Owner serialization across services remains
     * the executor's responsibility. An empty ready set consumes no capacity. */
    public Optional<Lease<K>> select(List<Request<K>> ready) { return select(ready, ready); }
    /** Queued heads include work temporarily excluded by owner serialization.
     * They retain service entitlement while only ready heads can receive a lease. */
    public Optional<Lease<K>> select(List<Request<K>> ready, List<Request<K>> queued) {
        if(ready.size()>maximumReady || queued.size()>maximumAccounts)throw new IllegalArgumentException("ready head capacity exceeded");
        if(outstanding.size()>=maximumReady)return Optional.empty();
        var waiting=new HashMap<Key<K>,Request<K>>();
        for(var request:queued) {
            var key=new Key<>(request.owner(),request.service());
            if(waiting.putIfAbsent(key,request)!=null)throw new IllegalArgumentException("duplicate queued owner/service head");
        }
        var keys=new HashSet<Key<K>>();
        for(var request:ready) {
            var key=new Key<>(request.owner(),request.service());
            if(!keys.add(key))throw new IllegalArgumentException("duplicate owner/service head");
            if(!request.equals(waiting.get(key)))throw new IllegalArgumentException("eligible head is not queued");
        }
        // Running work is awake too, even after its dispatch left the queue.
        for(var lease:outstanding.values()) {
            var request=lease.request();var key=new Key<>(request.owner(),request.service());
            var prior=waiting.putIfAbsent(key,request);
            if(prior!=null && !prior.equals(request))throw new IllegalArgumentException("running owner weight changed");
        }
        int missing=0;
        for(var entry:waiting.entrySet()) {
            var account=accounts.get(entry.getKey());
            if(account==null)missing++;
            else if(account.weight!=entry.getValue().weight())throw new IllegalArgumentException("owner weight changed without retirement");
        }
        if(accounts.size()+missing>maximumAccounts)throw new IllegalStateException("CPU account directory capacity exceeded");
        var awake=EnumSet.noneOf(Service.class);
        for(var request:waiting.values())awake.add(request.service());
        for(var service:awake)if(!previousGroups.contains(service))groups.get(service).runtime=Math.max(groups.get(service).runtime,floor);
        for(var entry:waiting.entrySet()) {
            var request=entry.getValue();var key=entry.getKey();
            var account=accounts.computeIfAbsent(key,ignored->new Account(request.weight(),groups.get(request.service()).floor));
            // Only a real sleep discards accumulated entitlement. A queued
            // sibling blocked by this owner's running slice is not asleep.
            if(!previous.contains(key))account.runtime=Math.max(account.runtime,groups.get(request.service()).floor);
        }
        previous=Set.copyOf(waiting.keySet());previousGroups=Set.copyOf(awake);
        if(ready.isEmpty())return Optional.empty();
        var active=EnumSet.noneOf(Service.class);
        for(var request:ready)active.add(request.service());
        // Offset the weighted mean: multiplying and dividing the full runtime
        // can round below even a single runnable account, leaving no eligible
        // entity. The minimum must always remain eligible at large runtimes.
        double groupBase=active.stream().mapToDouble(service->groups.get(service).runtime).min().orElseThrow();
        double groupMean=0;int groupWeight=0;
        for(var service:active){groupMean+=(groups.get(service).runtime-groupBase)*service.weight;groupWeight+=service.weight;}
        groupMean=groupBase+groupMean/groupWeight;
        Service chosen=null;double deadline=Double.POSITIVE_INFINITY;
        for(var service:active) {
            var group=groups.get(service);
            double due=group.runtime+(double)service.slice/service.weight;
            if(group.runtime<=groupMean && due<deadline){chosen=service;deadline=due;}
        }
        var selectedService=Objects.requireNonNull(chosen);
        double minimum=Double.POSITIVE_INFINITY;
        for(var request:ready)if(request.service()==chosen) {
            double runtime=accounts.get(new Key<>(request.owner(),chosen)).runtime;
            minimum=Math.min(minimum,runtime);
        }
        double mean=0;int weight=0;
        for(var request:ready)if(request.service()==chosen) {
            mean+=(accounts.get(new Key<>(request.owner(),chosen)).runtime-minimum)*request.weight();weight+=request.weight();
        }
        mean=minimum+mean/weight;
        Request<K> selected=null;deadline=Double.POSITIVE_INFINITY;
        for(var request:ready)if(request.service()==chosen) {
            double runtime=accounts.get(new Key<>(request.owner(),chosen)).runtime;
            double due=runtime+(double)chosen.slice/request.weight();
            if(runtime<=mean && due<deadline){selected=request;deadline=due;}
        }
        var request=Objects.requireNonNull(selected);
        groups.get(selectedService).floor=Math.max(groups.get(selectedService).floor,minimum);
        floor=Math.max(floor,active.stream().mapToDouble(service->groups.get(service).runtime).min().orElse(floor));
        var lease=new Lease<>(++sequence,request);
        outstanding.put(lease.sequence(),lease);
        debit(request,selectedService.slice);
        return Optional.of(lease);
    }
    /** Complete exactly once, including cancellation and failure. Reservations
     * are reconciled to actual CPU, never elapsed waiting or the slice count. */
    public void complete(Lease<K> lease,long measuredCpuNanos) {
        if(measuredCpuNanos<0)throw new IllegalArgumentException("negative CPU service");
        if(outstanding.get(lease.sequence())!=lease)throw new IllegalArgumentException("foreign or completed CPU lease");
        outstanding.remove(lease.sequence());
        debit(lease.request(),measuredCpuNanos-lease.request().service().slice);
        advanceFloors(lease.request());
        var group=groups.get(lease.request().service());group.cpuNanos=Math.addExact(group.cpuNanos,measuredCpuNanos);
        slices++;cpuNanos=Math.addExact(cpuNanos,measuredCpuNanos);
    }
    private void advanceFloors(Request<K> completed) {
        // Idle borrowing is not debt to future arrivals. Include running leases
        // even when the executor has just observed an empty ready-head window.
        var active=new HashSet<>(previous);
        active.add(new Key<>(completed.owner(),completed.service()));
        for(var lease:outstanding.values())active.add(new Key<>(lease.request().owner(),lease.request().service()));
        var services=EnumSet.noneOf(Service.class);
        for(var service:Service.values()) {
            double minimum=Double.POSITIVE_INFINITY;
            for(var key:active)if(key.service()==service)minimum=Math.min(minimum,accounts.get(key).runtime);
            if(minimum!=Double.POSITIVE_INFINITY) {
                groups.get(service).floor=Math.max(groups.get(service).floor,minimum);services.add(service);
            }
        }
        floor=Math.max(floor,services.stream().mapToDouble(service->groups.get(service).runtime).min().orElse(floor));
    }
    private void debit(Request<K> request,long cpu) {
        accounts.get(new Key<>(request.owner(),request.service())).runtime+=(double)cpu/request.weight();
        groups.get(request.service()).runtime+=(double)cpu/request.service().weight;
    }
    /** End a completed transient owner's lifetime. The executor must have no
     * queued continuations for this owner. Sleeping operations must retain their
     * account; completion preserves aggregate CPU and service-class history. */
    public void retire(K owner) {
        Objects.requireNonNull(owner);
        if(outstanding.values().stream().anyMatch(lease->lease.request().owner().equals(owner)))
            throw new IllegalStateException("cannot retire an executing CPU owner");
        accounts.keySet().removeIf(key->key.owner().equals(owner));
        var retained=new HashSet<>(previous);
        retained.removeIf(key->key.owner().equals(owner));
        previous=Set.copyOf(retained);
    }
    public Snapshot snapshot() {
        var cpu=new EnumMap<Service,Long>(Service.class);groups.forEach((service,group)->cpu.put(service,group.cpuNanos));
        return new Snapshot(accounts.size(),outstanding.size(),slices,cpuNanos,cpu);
    }
}
