package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;

/** Bounded, work-conserving admission and weighted rotation; no resident or job knowledge. */
final class PedestrianPlanningFairness {
    enum Lane { CLEARANCE, MOVEMENT, OPERATION, LOCAL, DISTANT, ESTIMATE }
    private static final Lane[] LANES = Lane.values();
    private static final List<Lane> ROTATION = List.of(Lane.CLEARANCE, Lane.MOVEMENT, Lane.OPERATION, Lane.DISTANT,
            Lane.CLEARANCE, Lane.MOVEMENT, Lane.LOCAL, Lane.DISTANT, Lane.ESTIMATE);
    private final Map<PedestrianRouteRequest, Lane> lanes = new HashMap<>();
    private final Map<PedestrianRouteRequest, Long> arrivalOrder = new HashMap<>();
    private final Map<PedestrianRouteRequest, Long> waitingOrder = new HashMap<>();
    private final Set<PedestrianRouteRequest> served = new HashSet<>();
    private final Map<PedestrianRouteRequest, Integer> returnedWork = new HashMap<>();
    private final EnumMap<Lane, NavigableMap<Long, PedestrianRouteRequest>> waiting = new EnumMap<>(Lane.class);
    private final EnumMap<Lane, NavigableMap<Long, PedestrianRouteRequest>> localWaiting = new EnumMap<>(Lane.class);
    private static final Comparator<ScheduledExecutionOwner> OWNER_ORDER = Comparator.nullsFirst(
            Comparator.comparing(ScheduledExecutionOwner::kind).thenComparing(ScheduledExecutionOwner::subject));
    private Function<PedestrianRouteRequest, ScheduledExecutionOwner> ownerOf = request -> null;
    private final EnumMap<Lane, ScheduledExecutionOwner> lastGrant = new EnumMap<>(Lane.class);
    private final EnumMap<Lane, ScheduledExecutionOwner> lastAdmission = new EnumMap<>(Lane.class);
    // Movement alternates a bounded short-departure opportunity with its ordinary FIFO turn.
    private final NavigableSet<PedestrianRouteRequest> nearDepartures = new TreeSet<>(Comparator
            .comparingLong(PedestrianPlanningFairness::minimumDistance)
            .thenComparingLong(request -> waitingOrder.get(request)));
    private final Set<ScheduledExecutionOwner> oldestMovementNext = new HashSet<>();
    boolean movementBacklogged() { return waiting.get(Lane.MOVEMENT).size() > quota(Lane.MOVEMENT); }
    private final Set<ScheduledExecutionOwner> oldestEstimateNext = new HashSet<>();
    void owners(Function<PedestrianRouteRequest, ScheduledExecutionOwner> ownerOf) { this.ownerOf = Objects.requireNonNull(ownerOf); }
    private long nextOrder;
    private int cursor;
    PedestrianPlanningFairness() { for (var lane : LANES) { waiting.put(lane, new TreeMap<>()); localWaiting.put(lane, new TreeMap<>()); } }
    private boolean canProbe(PedestrianRouteRequest request) {
        return request.canProbeLocally() || request.usesCompactTopology();
    }
    record Address(Lane lane, Long waitingOrder, long arrivalOrder, boolean served, int returnedWork) { }
    Address capture(PedestrianRouteRequest request) {
        return new Address(lane(request), waitingOrder.get(request), Objects.requireNonNull(arrivalOrder.get(request)), served.contains(request), returnedWork.getOrDefault(request, 0));
    }

    void requested(PedestrianRouteRequest request, PedestrianPlanningService service) {
        // Immediate reactions share the existing responsive quota/rotation;
        // ordinary and distant work retain their guaranteed service.
        var lane = service == PedestrianPlanningService.PASSAGE_CLEARANCE || service == PedestrianPlanningService.IMMEDIATE_REACTION
                ? Lane.CLEARANCE
                : service == PedestrianPlanningService.MOVEMENT_EXECUTION ? Lane.MOVEMENT
                : service == PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION ? Lane.OPERATION
                : service == PedestrianPlanningService.LOCAL_TRANSFER_ESTIMATE ? Lane.LOCAL
                : request.extent().estimateOnly() ? Lane.ESTIMATE
                : request.targets().stream().allMatch(goal -> PedestrianLocalSearch.nearby(request.start(), goal)) ? Lane.LOCAL : Lane.DISTANT;
        var old = lanes.get(request);
        if (old != null && old.compareTo(lane) <= 0) return;
        var order = waitingOrder.get(request);
        if (order != null) { if (old == Lane.MOVEMENT) nearDepartures.remove(request); waiting.get(old).remove(order); localWaiting.get(old).remove(order); }
        lanes.put(request, lane);
        if (order != null) { if (lane == Lane.MOVEMENT) nearDepartures.add(request); waiting.get(lane).put(order, request); if (canProbe(request)) localWaiting.get(lane).put(order, request); }
    }
    Lane lane(PedestrianRouteRequest request) { return Objects.requireNonNull(lanes.get(request)); }
    int quota(Lane lane) {
        // Keep eight protected searches. Contact/worker selection must not own
        // the slots needed to execute already admitted movement. Every other
        // class retains a minimum and can borrow unused capacity as before.
        return switch (lane) { case CLEARANCE, DISTANT -> 2; case MOVEMENT, OPERATION, LOCAL, ESTIMATE -> 1; };
    }
    private long count(Collection<PedestrianRouteRequest> active, Lane lane) {
        return active.stream().filter(request -> lane(request) == lane).count();
    }
    void defer(PedestrianRouteRequest request) {
        if (waitingOrder.containsKey(request)) return;
        // Original age protects long-search progress. Service order is separate:
        // a returned borrowed slice goes behind peers still awaiting admission.
        long order = nextOrder = Math.incrementExact(nextOrder);
        arrivalOrder.putIfAbsent(request, order);
        waitingOrder.put(request, order); waiting.get(lane(request)).put(order, request);
        if (lane(request) == Lane.MOVEMENT) nearDepartures.add(request);
        if (canProbe(request)) localWaiting.get(lane(request)).put(order, request);
    }
    void admit(PedestrianRouteRequest request) {
        served.remove(request); returnedWork.remove(request);
        if (waitingOrder.containsKey(request) && lane(request) == Lane.MOVEMENT) nearDepartures.remove(request);
        var order = waitingOrder.remove(request);
        if (order != null) { waiting.get(lane(request)).remove(order); localWaiting.get(lane(request)).remove(order); }
    }
    PedestrianRouteRequest nextAdmission(Collection<PedestrianRouteRequest> active) {
        return nextAdmission(active, eligibleHeads(request -> true));
    }
    /** Only retained cursors can fail eligibility while allocation is open,
     * so head discovery skips at most the bounded cursor inventory. */
    Collection<PedestrianRouteRequest> eligibleHeads(java.util.function.Predicate<PedestrianRouteRequest> eligible) {
        return eligibleHeads(eligible, lane -> true);
    }
    Collection<PedestrianRouteRequest> eligibleHeads(java.util.function.Predicate<PedestrianRouteRequest> eligible,
            java.util.function.Predicate<Lane> allowedLane) {
        var heads = eligibleHeads(waiting, eligible, allowedLane);
        if (allowedLane.test(Lane.MOVEMENT)) {
            int remaining = 8;
            for (var request : nearDepartures) if (eligible.test(request)) {
                heads.add(request);
                if (--remaining == 0) break;
            }
        }
        return heads;
    }
    Collection<PedestrianRouteRequest> eligibleProbeHeads(java.util.function.Predicate<PedestrianRouteRequest> eligible,
            java.util.function.Predicate<Lane> allowedLane) {
        return eligibleHeads(localWaiting, eligible, allowedLane);
    }
    private Collection<PedestrianRouteRequest> eligibleHeads(EnumMap<Lane, NavigableMap<Long, PedestrianRouteRequest>> index,
            java.util.function.Predicate<PedestrianRouteRequest> eligible, java.util.function.Predicate<Lane> allowedLane) {
        var heads = new ArrayList<PedestrianRouteRequest>();
        for (var lane : LANES) {
            if (!allowedLane.test(lane)) continue;
            // A bounded view of new requests complements the complete set of
            // already retained cursors. Pure callers still use FIFO.
            int lookahead = 8;
            for (var request : index.get(lane).values()) if (eligible.test(request)) {
                heads.add(request);
                if (--lookahead == 0) break;
            }
        }
        return heads;
    }
    PedestrianRouteRequest nextAdmission(Collection<PedestrianRouteRequest> active, Collection<PedestrianRouteRequest> eligible) {
        if (eligible.isEmpty()) return null;
        var heads = new PedestrianRouteRequest[LANES.length];
        var owners = new ScheduledExecutionOwner[LANES.length];
        for (var request : eligible) {
            var order = waitingOrder.get(request);
            if (order == null) continue;
            var lane = lane(request);
            int index = lane.ordinal();
            var previous = heads[index];
            var owner = ownerOf.apply(request);
            int priority = previous == null ? -1 : compareOwners(owner, owners[index], lastAdmission.get(lane));
            if (priority < 0 || priority == 0 && compareWaiting(lane, owner, request, previous) < 0) {
                heads[index] = request;
                owners[index] = owner;
            }
        }
        int[] activeCounts = new int[LANES.length];
        for (var request : active) activeCounts[lane(request).ordinal()]++;
        PedestrianRouteRequest oldest = null;
        for (var lane : LANES) {
            int index = lane.ordinal();
            var head = heads[index];
            if (head == null) continue;
            if (activeCounts[index] < quota(lane)) return head;
            if (oldest == null || waitingOrder.get(head) < waitingOrder.get(oldest)) oldest = head;
        }
        return oldest;
    }
    private int compareWaiting(Lane lane, ScheduledExecutionOwner owner, PedestrianRouteRequest first, PedestrianRouteRequest second) {
        if (lane == Lane.ESTIMATE && !oldestEstimateNext.contains(owner)
                || lane == Lane.MOVEMENT && !oldestMovementNext.contains(owner)) {
            int distance = Long.compare(minimumDistance(first), minimumDistance(second));
            if (distance != 0) return distance;
        }
        return Long.compare(waitingOrder.get(first), waitingOrder.get(second));
    }
    private static long minimumDistance(PedestrianRouteRequest request) {
        long minimum = Long.MAX_VALUE;
        for (var target : request.targets()) minimum = Math.min(minimum, request.start().manhattanDistance(target));
        return minimum;
    }
    boolean needsQuota(PedestrianRouteRequest demand, Collection<PedestrianRouteRequest> active) {
        return count(active, lane(demand)) < quota(lane(demand));
    }
    PedestrianRouteRequest yieldFor(PedestrianRouteRequest demand, Collection<PedestrianRouteRequest> active,
                                     Collection<PedestrianRouteRequest> ready) {
        var wanted = lane(demand);
        boolean reclaimQuota = count(active, wanted) < quota(wanted);
        // Reclaim another service's borrowed slots only at a slice boundary,
        // protecting its minimum while its other searches are in flight.
        PedestrianRouteRequest victim = null;
        // A borrowed slot belongs to all waiting peers after its quantum, not
        // permanently to the lane that first found spare capacity. Its lane's
        // oldest guaranteed quota remains protected below.
        for (var request : ready) {
            var candidateLane = lane(request);
            if (reclaimQuota ? candidateLane == wanted : !served.contains(request)) continue;
            long order = arrivalOrder.get(request);
            if (victim != null && order <= arrivalOrder.get(victim)) continue;
            int olderNeeded = quota(candidateLane);
            for (var other : active) {
                if (lane(other) == candidateLane && arrivalOrder.get(other) < order && --olderNeeded == 0) {
                    victim = request;
                    break;
                }
            }
        }
        // A minimum belongs to the service. After a real work quantum a
        // same-service peer may replace it while other quotas stay protected.
        if (victim == null && !reclaimQuota) {
            for (var request : ready)
                if (lane(request) == wanted && served.contains(request)
                        && (victim == null || arrivalOrder.get(request) < arrivalOrder.get(victim))) victim = request;
        }
        return victim;
    }
    void sliceReturned(PedestrianRouteRequest request, int work) {
        sliceReturned(request, work, false);
    }
    void sliceReturned(PedestrianRouteRequest request, int work, boolean cpuYielded) {
        if (work < 0) throw new IllegalArgumentException("negative returned search work");
        int quantum = HierarchicalPedestrianSearch.MIN_SLICE_WORK;
        int prior = returnedWork.getOrDefault(request, 0);
        int completed = prior + Math.min(work, quantum - prior);
        returnedWork.put(request, completed);
        // A real host CPU grant may end before a coarse algorithm unit does.
        // Capacity admission now retains every needed prefix, so that returned
        // grant can rotate normally without manufacturing lost search work.
        if (completed == quantum || cpuYielded) served.add(request);
    }
    PedestrianRouteRequest take(Collection<PedestrianRouteRequest> ready, Predicate<PedestrianRouteRequest> runnable) {
        int occupied = 0;
        for (var request : ready) if (runnable.test(request)) occupied |= 1 << lane(request).ordinal();
        if (occupied == 0) return null;
        for (int i = 0; i < ROTATION.size(); i++) {
            var lane = ROTATION.get(cursor);
            cursor = (cursor + 1) % ROTATION.size();
            if ((occupied & (1 << lane.ordinal())) == 0) continue;

            var previous = lastGrant.get(lane);
            PedestrianRouteRequest selected = null;
            ScheduledExecutionOwner selectedOwner = null;
            for (var request : ready) {
                if (lane(request) != lane || !runnable.test(request)) continue;
                var owner = ownerOf.apply(request);
                if (selected == null || compareOwners(owner, selectedOwner, previous) < 0) {
                    selected = request;
                    selectedOwner = owner;
                }
            }
            ready.remove(selected);
            lastGrant.put(lane, selectedOwner);
            return selected;
        }
        throw new IllegalStateException("nonempty planning rotation lost its declared lane");
    }
    private static int compareOwners(ScheduledExecutionOwner first, ScheduledExecutionOwner second, ScheduledExecutionOwner previous) {
        if (Objects.equals(first, second)) return 0;
        int wrapped = Boolean.compare(OWNER_ORDER.compare(first, previous) <= 0, OWNER_ORDER.compare(second, previous) <= 0);
        return wrapped == 0 ? OWNER_ORDER.compare(first, second) : wrapped;
    }
    void rememberAdmission(PedestrianRouteRequest request) {
        var lane = lane(request);
        var owner = ownerOf.apply(request);
        lastAdmission.put(lane, owner);
        // Protect FIFO turns as well as a chance for a nearer estimate. Keep
        // the rotation per owner, because the lane is shared by many owners.
        if (lane == Lane.MOVEMENT && !oldestMovementNext.add(owner)) oldestMovementNext.remove(owner);
        if (lane == Lane.ESTIMATE && !oldestEstimateNext.add(owner)) oldestEstimateNext.remove(owner);
    }
    void restore(PedestrianRouteRequest request, Address address) {
        lanes.put(request, Objects.requireNonNull(address.lane()));
        arrivalOrder.put(request, address.arrivalOrder());
        if (address.served()) served.add(request);
        if (address.returnedWork() > 0) returnedWork.put(request, address.returnedWork());
        if (address.waitingOrder() != null) {
            waitingOrder.put(request, address.waitingOrder());
            if (address.lane() == Lane.MOVEMENT) nearDepartures.add(request);
            waiting.get(address.lane()).put(address.waitingOrder(), request);
            if (canProbe(request)) localWaiting.get(address.lane()).put(address.waitingOrder(), request);
        }
    }
    void remove(PedestrianRouteRequest request) { admit(request); lanes.remove(request); arrivalOrder.remove(request); }
    void clear() { nearDepartures.clear(); oldestMovementNext.clear(); lastGrant.clear(); lastAdmission.clear(); oldestEstimateNext.clear(); lanes.clear(); arrivalOrder.clear(); waitingOrder.clear(); served.clear();
        returnedWork.clear(); waiting.values().forEach(Map::clear); localWaiting.values().forEach(Map::clear); nextOrder = 0; cursor = 0; }
}
