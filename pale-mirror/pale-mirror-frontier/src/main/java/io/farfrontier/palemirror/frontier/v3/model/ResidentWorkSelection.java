package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.List;
import java.util.Optional;

/** Read-only shared selection. Refused candidates acquire no job, resource or body claim. */
public final class ResidentWorkSelection {
    private final List<ResidentWorkAvailabilityPort> opportunities;
    public ResidentWorkSelection(List<ResidentWorkAvailabilityPort> opportunities) {
        this.opportunities = List.copyOf(opportunities);
        if (this.opportunities.stream().map(ResidentWorkAvailabilityPort::kind).distinct().count() != this.opportunities.size())
            throw new IllegalArgumentException("work preference composition has competing family opportunity owners");
    }

    /** Only the opportunity's family can certify its positive or negative answer. */
    public static final class Preference {
        private final FrontierBootstrap bootstrap;
        private final ResidentProfile resident;
        private final ResidentWorkKind requested;
        private final long atTick;
        private final java.util.Map<ResidentWorkKind, Integer> priorities;
        private final List<ResidentWorkAvailabilityPort.Read> reads;
        private final boolean preferred;
        private Preference(FrontierWorldState state, ResidentProfile resident, ResidentWorkKind requested, long atTick, ResidentWorkPermissions permissions,
                List<ResidentWorkAvailabilityPort.Read> reads, boolean preferred) {
            bootstrap = state.bootstrap(); this.resident = resident; priorities = priorities(permissions, resident);
            this.requested = requested; this.atTick = atTick; this.reads = List.copyOf(reads); this.preferred = preferred;
        }
        public SubjectId residentId() { return resident.id(); }
        public ResidentWorkKind requested() { return requested; }
        public boolean preferred() { return preferred; }
        public java.util.Optional<Long> recheckAt() {
            return reads.stream().flatMap(read -> read.recheckAt().stream()).min(Long::compareTo);
        }
        public boolean current(FrontierWorldState state, long now) {
            return state.bootstrap() == bootstrap && now >= atTick && resident.equals(state.humanPopulation().resident(resident.id()))
                    && priorities.equals(priorities(state, resident)) && reads.stream().allMatch(read -> read.current(state, now));
        }
        private static java.util.Map<ResidentWorkKind, Integer> priorities(FrontierWorldState state, ResidentProfile resident) {
            return priorities(SettlementWorkPolicy.permissions(state, resident.settlementId()), resident);
        }
        private static java.util.Map<ResidentWorkKind, Integer> priorities(ResidentWorkPermissions permissions, ResidentProfile resident) {
            var result = new java.util.EnumMap<ResidentWorkKind, Integer>(ResidentWorkKind.class);
            for (var kind : ResidentWorkKind.values()) if (permissions.permits(kind, resident.id()))
                result.put(kind, permissions.priority(kind, resident.id()));
            return java.util.Map.copyOf(result);
        }
    }
    public Optional<Preference> readPreference(FrontierWorldState state, ResidentProfile resident,
            ResidentWorkKind requested, long atTick) {
        var preparation = preparePreference(state, resident, requested, atTick);
        while (!preparation.advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline())) {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException("work preference interrupted");
        }
        return preparation.result();
    }
    public PreferencePreparation preparePreference(FrontierWorldState state, ResidentProfile resident, ResidentWorkKind requested, long atTick) {
        if (atTick < 0) throw new IllegalArgumentException("work preference needs canonical time");
        return new PreferencePreparation(state, resident, requested, atTick, SettlementWorkPolicy.permissions(state, resident.settlementId()));
    }
    /** Adopted owners supply their own permission publication; no legacy policy is reconstructed. */
    public PreferencePreparation preparePreference(FrontierWorldState opportunities, ResidentProfile resident,
            ResidentWorkKind requested, long atTick, ResidentWorkPermissions permissions) {
        if (atTick < 0) throw new IllegalArgumentException("work preference needs canonical time");
        return new PreferencePreparation(opportunities, resident, requested, atTick, permissions);
    }
    /** The selector owns only family order and nominal results. Each family owns
     * its own retained algorithm cursor and acquires the shared CPU budget. */
    public final class PreferencePreparation {
        private final FrontierWorldState snapshot;
        private final ResidentProfile resident;
        private final ResidentWorkKind requested;
        private final long at;
        private final ResidentWorkPermissions policy;
        private final java.util.ArrayList<ResidentWorkAvailabilityPort.Read> reads = new java.util.ArrayList<>();
        private int cursor;
        private ResidentWorkAvailabilityPort.ReadCalculation calculation;
        private boolean done;
        private Optional<Preference> result = Optional.empty();
        private PreferencePreparation(FrontierWorldState snapshot, ResidentProfile resident, ResidentWorkKind requested, long at, ResidentWorkPermissions permissions) {
            this.snapshot = snapshot; this.resident = resident; this.requested = requested; this.at = at;
            policy = java.util.Objects.requireNonNull(permissions);
        }
        public boolean advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
            if (done) return true;
            int priority = policy.priority(requested, resident.id());
            while (cursor < opportunities.size()) {
                var port = opportunities.get(cursor);
                if (port.kind() == requested || !policy.permits(port.kind(), resident.id())
                        || policy.priority(port.kind(), resident.id()) >= priority || resident.capability(port.capability()) <= 0) {
                    cursor++; continue;
                }
                if (calculation == null) calculation = port.prepareRead(snapshot, resident, at);
                boolean[] complete = {false};
                var readiness = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.inspectAvailability(() -> {
                    complete[0] = calculation.advance(budget);
                    return complete[0] && calculation.result().map(ResidentWorkAvailabilityPort.Read::available).orElse(false);
                });
                if (!complete[0]) return false;
                var captured = calculation.result();
                if (captured.isEmpty()) { done = true; return true; }
                var read = captured.orElseThrow();
                if (read.kind() != port.kind() || !read.resident().equals(resident) || read.bootstrap() != snapshot.bootstrap() || read.atTick() != at)
                    throw new IllegalArgumentException("work opportunity proof changed its declared family, resident or clock");
                reads.add(read); calculation = null; cursor++;
                if (readiness == io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.Readiness.READY) {
                    result = Optional.of(new Preference(snapshot, resident, requested, at, policy, reads, false)); done = true; return true;
                }
            }
            result = Optional.of(new Preference(snapshot, resident, requested, at, policy, reads, true)); done = true; return true;
        }
        public Optional<Preference> result() {
            if (!done) throw new IllegalStateException("work preference calculation is not complete");
            return result;
        }
    }

    /** A pending calculation is neither refusal nor permission to speculate over
     * every following worker. Known unavailable geometry can still try another. */
    public record Discovery<T>(Optional<ResidentWorkOffer<T>> offer, boolean planning) {
        public Discovery { java.util.Objects.requireNonNull(offer); }
    }
    public <T> Discovery<T> assess(FrontierWorldState state, ResidentProfile resident,
                                  long atTick, ResidentWorkProvider<T> provider) {
        return observe(() -> offer(state, resident, atTick, provider));
    }
    private static <T> Discovery<T> observe(java.util.function.Supplier<Optional<ResidentWorkOffer<T>>> discovery) {
        var observed = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.observe(discovery);
        boolean planning = observed.result().isEmpty() && observed.requests().stream().anyMatch(request ->
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.peek(request.geometry(),
                        request.start(), request.target(), request.extent()).map(result -> result.status()
                            == io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.PLANNING).orElse(true));
        return new Discovery<>(observed.result(), planning);
    }

    /** Common selection never interprets concrete jobs, crop phases or station phases. */
    private <T> Optional<ResidentWorkOffer<T>> offer(FrontierWorldState state, ResidentProfile resident,
                                                          long atTick, ResidentWorkProvider<T> provider) {
        if (atTick < 0) throw new IllegalArgumentException("work selection needs canonical time");
        if (!admissible(state, resident, provider.kind(), provider.capability(), atTick)
                || !ResidentActivityCoordinator.mayStartOrdinaryWork(state, resident.id(), atTick)
                || !preferred(state, resident, provider.kind(), atTick))
            return Optional.empty();
        return discover(state, resident, atTick, provider);
    }

    /** Current admission facts, not a second ranking of a producer's accepted offer.
     * Event reducers use this boundary without invoking any opportunity/planning port. */
    public boolean admissible(FrontierWorldState state, ResidentProfile resident,
                              ResidentWorkKind kind, HumanCapability capability, long atTick) {
        if (atTick < 0) throw new IllegalArgumentException("work admission needs canonical time");
        return resident.equals(state.humanPopulation().resident(resident.id()))
                && SettlementWorkPolicy.permissions(state, resident.settlementId()).permits(kind, resident.id())
                && resident.capability(capability) > 0
                && SettlementWorkforce.availableForNewAssignment(state, resident)
                && HumanAssignmentProjection.compile(state).idle(resident.id())
                && ResidentActivityPreferences.work(state.humanPopulation().schedule(resident.settlementId()), atTick)
                    .outranks(ResidentActivityPreferences.Priority.IDLE)
                && ActorExecutionCoordinator.ordinaryWorkAdmission(state, resident.id()).permitted();
    }

    private static <T> Optional<ResidentWorkOffer<T>> discover(FrontierWorldState state, ResidentProfile resident,
                                                              long atTick, ResidentWorkProvider<T> provider) {
        var offered = provider.discover(state, resident, atTick);
        offered.ifPresent(value -> {
            if (value.kind() != provider.kind() || !value.residentId().equals(resident.id()))
                throw new IllegalArgumentException("work provider returned a foreign permission or resident");
        });
        return offered;
    }

    public <T> List<ResidentWorkOffer<T>> offers(FrontierWorldState state, SubjectId settlementId,
                                                       long atTick, ResidentWorkProvider<T> provider) {
        var offers = new java.util.ArrayList<ResidentWorkOffer<T>>();
        for (var resident : eligibleInOrder(state, settlementId, provider.kind(), provider.capability(), atTick)) {
            var discovered = observe(() -> discover(state, resident, atTick, provider));
            discovered.offer().ifPresent(offers::add);
            if (discovered.planning()) break;
        }
        return List.copyOf(offers);
    }

    /** Materialized selection for callers which must rank or inspect the whole roster. */
    public List<ResidentProfile> eligible(FrontierWorldState state, SubjectId settlementId,
                                                 ResidentWorkKind work, HumanCapability capability, long atTick) {
        var result = new java.util.ArrayList<ResidentProfile>();
        eligibleInOrder(state, settlementId, work, capability, atTick).forEach(result::add);
        return List.copyOf(result);
    }

    /** Preserve capability order, but assess activity, physical authority and
     * higher-priority work only when the caller reaches that candidate. A chosen
     * job or pending route must not trigger inquiries for unused later workers.
     * This is an immutable-snapshot iterator, not a current-admission proof. */
    public Iterable<ResidentProfile> eligibleInOrder(FrontierWorldState state, SubjectId settlementId,
                                                 ResidentWorkKind work, HumanCapability capability, long atTick) {
        if (atTick < 0L) throw new IllegalArgumentException("work selection needs canonical time");
        return () -> SettlementWorkforce.candidates(state, settlementId, work, capability).stream()
                .filter(resident -> ResidentActivityCoordinator.mayStartOrdinaryWork(state, resident.id(), atTick))
                .filter(resident -> ActorExecutionCoordinator.ordinaryWorkAdmission(state, resident.id()).permitted())
                .filter(resident -> preferred(state, resident, work, atTick))
                .iterator();
    }

    /** Only executable higher-priority opportunities win; an unavailable station cannot trap a resident. */
    private boolean preferred(FrontierWorldState state, ResidentProfile resident, ResidentWorkKind requested, long atTick) {
        var policy = SettlementWorkPolicy.permissions(state, resident.settlementId());
        int priority = policy.priority(requested, resident.id());
        return opportunities.stream().filter(port -> port.kind() != requested && policy.permits(port.kind(), resident.id())
                        && policy.priority(port.kind(), resident.id()) < priority
                        && resident.capability(port.capability()) > 0)
                .noneMatch(port -> port.readiness(state, resident, atTick)
                    == io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.Readiness.READY);
    }

}
