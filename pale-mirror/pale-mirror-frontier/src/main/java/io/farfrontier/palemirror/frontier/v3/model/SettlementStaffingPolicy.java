package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Deterministic permission producer, not an assignment, actor or resource owner. */
public final class SettlementStaffingPolicy {
    private record Query(SubjectId home, long tick) { }
    private final List<SettlementStaffingPort> ports;
    private final ImmutableSnapshotView<Query, ResidentWorkPermissions> proposals = new ImmutableSnapshotView<>(4, 256);
    public SettlementStaffingPolicy(List<SettlementStaffingPort> ports) {
        this.ports = List.copyOf(ports);
        if (ports.size() != ResidentWorkKind.values().length
                || !ports.stream().map(SettlementStaffingPort::kind).collect(java.util.stream.Collectors.toSet())
                    .equals(EnumSet.allOf(ResidentWorkKind.class)))
            throw new IllegalArgumentException("staffing composition requires every kind exactly once");
    }
    public ResidentWorkPermissions propose(FrontierWorldState state, SubjectId home, long atTick) {
        return proposals.get(state, new Query(home, atTick), () -> calculate(state, home, atTick));
    }
    private ResidentWorkPermissions calculate(FrontierWorldState state, SubjectId home, long atTick) {
        var old = SettlementWorkPolicy.permissions(state, home);
        var assignments = HumanAssignmentProjection.compile(state);
        var household = state.humanPopulation().residents().values().stream()
                .filter(resident -> resident.settlementId().equals(home)).sorted(Comparator.comparing(ResidentProfile::id)).toList();
        Set<SubjectId> away = new HashSet<>();
        state.unitGroups().groups().values().stream()
                .filter(group -> group.phase() != io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup.Phase.CLOSED)
                .flatMap(group -> group.members().stream()).forEach(member -> away.add(member.actorId()));
        state.shipments().shipments().values().stream().filter(shipment -> !shipment.terminal())
                .forEach(shipment -> away.add(shipment.execution().actorId()));
        var workers = household.stream().map(resident -> new Worker(resident,
                state.actorLocations().get(resident.id()).condition().status() == ActorLifeStatus.ALIVE,
                !state.humanPopulation().migrations().containsKey(resident.id()), assignments.idle(resident.id()), away.contains(resident.id()))).toList();
        return allocate(home, old, workers, demands(state, home, atTick));
    }
    /** The same family ports supply immutable demand to the adopted economy. */
    public List<SettlementStaffingPort.Demand> demands(FrontierWorldState state, SubjectId home, long atTick) {
        return ports.stream().filter(port -> state.bootstrap().ruleset().labour().entries().containsKey(port.kind()))
                .map(port -> demand(state, home, port.kind(), atTick)).toList();
    }
    public SettlementStaffingPort.Demand demand(FrontierWorldState state, SubjectId home, ResidentWorkKind kind, long atTick) {
        var port = ports.stream().filter(value -> value.kind() == kind).findFirst().orElseThrow();
        var rules = Objects.requireNonNull(state.bootstrap().ruleset().labour().entries().get(kind), "undeclared staffing family");
        var demand = port.assess(state, home, rules, atTick);
        if (demand.kind() != port.kind() || demand.capability() != port.capability())
            throw new IllegalArgumentException("forged staffing family or capability declaration");
        return demand;
    }
    public record Worker(ResidentProfile resident, boolean alive, boolean local, boolean idle, boolean away) {
        public Worker { Objects.requireNonNull(resident); }
        /** Someone who sleeps, takes time off or is due to. They keep a job already begun, but no place is held for them until they get up. */
        public Worker atRest() { return new Worker(resident, alive, false, true, away); }
    }
    /** One allocator for both paths; publications never synthesize a legacy resident. */
    public static ResidentWorkPermissions allocate(SubjectId home, ResidentWorkPermissions old, List<Worker> inputWorkers,
            List<SettlementStaffingPort.Demand> inputDemands) {
        var workers = List.copyOf(inputWorkers);
        if (workers.stream().map(worker -> worker.resident().id()).distinct().count() != workers.size()
                || workers.stream().anyMatch(worker -> !worker.resident().settlementId().equals(home))
                || inputDemands.stream().map(SettlementStaffingPort.Demand::kind).distinct().count() != inputDemands.size())
            throw new IllegalArgumentException("staffing inputs must declare unique local residents and family demands");
        var household = workers.stream().map(Worker::resident).sorted(Comparator.comparing(ResidentProfile::id)).toList();
        var byId = workers.stream().collect(java.util.stream.Collectors.toMap(worker -> worker.resident().id(), worker -> worker));
        var local = workers.stream().filter(worker -> worker.local() && worker.alive()).map(Worker::resident)
                .sorted(Comparator.comparing(ResidentProfile::id)).toList();
        var demands = inputDemands.stream().sorted(Comparator.comparingInt(SettlementStaffingPort.Demand::priority)
                .thenComparingInt(value -> value.kind().wireTag())).toList();
        var next = new EnumMap<ResidentWorkKind, Map<SubjectId, Integer>>(ResidentWorkKind.class);
        var reserves = new EnumMap<ResidentWorkKind, Integer>(ResidentWorkKind.class);
        var selectedByKind = new EnumMap<ResidentWorkKind, Set<SubjectId>>(ResidentWorkKind.class);
        var rosters = new EnumMap<ResidentWorkKind, LinkedHashMap<SubjectId, Integer>>(ResidentWorkKind.class);
        Set<SubjectId> allocatedCore = new HashSet<>();
        for (var demand : demands) {
            var roster = new LinkedHashMap<SubjectId, Integer>();
            // Busy ownership survives reassessment even when new work demand disappears.
            for (var resident : household) if (!byId.get(resident.id()).idle() && old.permits(demand.kind(), resident.id())
                    && !demand.yieldableOffers().contains(resident.id()))
                roster.put(resident.id(), old.priority(demand.kind(), resident.id()));
            for (var id : demand.retainedWorkers()) {
                var resident = byId.containsKey(id) ? byId.get(id).resident() : null;
                if (resident == null || !resident.settlementId().equals(home)
                        || byId.get(id).idle()) throw new IllegalArgumentException("staffing demand lost its exact retained worker"
                        + "; home=" + home.value() + "; kind=" + demand.kind() + "; actor=" + id.value()
                        + "; permitted=" + old.permits(demand.kind(), id) + "; assignment=" + byId.get(id));
                // Permission is an offer to start, not the ownership of a job.
                // An admitted job can publish after a newer roster withdrew
                // that offer; retain its actual worker until domain release.
                if (!demand.yieldableOffers().contains(id))
                    roster.put(id, old.permits(demand.kind(), id) ? old.priority(demand.kind(), id) : demand.priority());
            }
            Set<SubjectId> selected = new HashSet<>();
            demand.retainedWorkers().stream().filter(id -> !demand.yieldableOffers().contains(id) && !byId.get(id).away())
                    .filter(id -> local.stream().anyMatch(resident -> resident.id().equals(id))).forEach(selected::add);
            rosters.put(demand.kind(), roster); selectedByKind.put(demand.kind(), selected);
            select(local, byId, old, demand, allocatedCore, selected, roster, demand.minimumLocalStaff());
            // Essential local rosters are disjoint. Optional work remains a lower-priority offer.
            if (demand.minimumLocalStaff() > 0) allocatedCore.addAll(selected);
        }
        // A shortfall can justify releasing only a worker who could fill that
        // particular vacancy. Ownership remains in the current job until release.
        var yieldable = new HashMap<SubjectId, ResidentWorkKind>();
        for (var demand : demands) {
            for (var worker : demand.yieldableOffers()) yieldable.put(worker, demand.kind());
        }
        var transferring = new HashSet<SubjectId>();
        for (var receiver : demands) {
            int vacancies = receiver.minimumLocalStaff() - selectedByKind.get(receiver.kind()).size();
            if (vacancies <= 0) continue;
            local.stream().filter(worker -> yieldable.containsKey(worker.id()) && yieldable.get(worker.id()) != receiver.kind())
                    .filter(worker -> !allocatedCore.contains(worker.id()) && !transferring.contains(worker.id()) && !byId.get(worker.id()).away())
                    .filter(worker -> worker.capability(receiver.capability()) > 0 && receiver.eligible(worker.id()))
                    .sorted(Comparator.comparingInt((ResidentProfile worker) -> old.permits(yieldable.get(worker.id()), worker.id()) ? 1 : 0)
                            .thenComparingLong(worker -> receiver.completionTime(worker.id()))
                            .thenComparing(Comparator.comparingInt((ResidentProfile worker) -> worker.capability(receiver.capability())).reversed())
                            .thenComparing(ResidentProfile::id))
                    .limit(vacancies).map(ResidentProfile::id).toList().forEach(transferring::add);
        }
        var available = transferring.isEmpty() ? local : local.stream().filter(worker -> !transferring.contains(worker.id())).toList();
        for (var demand : demands) {
            var selected = selectedByKind.get(demand.kind()); var roster = rosters.get(demand.kind());
            select(available, byId, old, demand, allocatedCore, selected, roster, demand.targetWorkers());
            if (demand.minimumLocalStaff() > 0) allocatedCore.addAll(selected);
            next.put(demand.kind(), Map.copyOf(roster));
            long livingLocal = roster.keySet().stream().filter(id -> !byId.get(id).away())
                    .filter(id -> byId.get(id).alive()).count();
            reserves.put(demand.kind(), (int) Math.min(demand.minimumLocalStaff(), livingLocal));
        }
        return new ResidentWorkPermissions(next, reserves);
    }
    private static void select(List<ResidentProfile> local, Map<SubjectId, Worker> byId, ResidentWorkPermissions old,
            SettlementStaffingPort.Demand demand, Set<SubjectId> allocatedCore, Set<SubjectId> selected,
            LinkedHashMap<SubjectId, Integer> roster, int target) {
        var candidates = candidates(local, byId, old, demand, allocatedCore, selected);
        for (var resident : candidates) {
            if (selected.size() >= target || roster.size() >= ResidentWorkPermissions.MAX_WORKERS_PER_KIND) break;
            selected.add(resident.id()); roster.put(resident.id(), demand.priority());
        }
    }

    private static List<ResidentProfile> candidates(List<ResidentProfile> local, Map<SubjectId, Worker> byId,
            ResidentWorkPermissions old, SettlementStaffingPort.Demand demand, Set<SubjectId> allocatedCore, Set<SubjectId> selected) {
        return local.stream()
                .filter(resident -> !selected.contains(resident.id()) && !byId.get(resident.id()).away() && (byId.get(resident.id()).idle() || demand.yieldableOffers().contains(resident.id()))
                        && (demand.minimumLocalStaff() == 0 || !allocatedCore.contains(resident.id()))
                        && resident.capability(demand.capability()) > 0 && demand.eligible(resident.id()))
                .sorted(Comparator.comparingLong((ResidentProfile resident) -> demand.completionTime(resident.id()))
                        .thenComparingInt(resident -> old.permits(demand.kind(), resident.id()) ? 0 : 1)
                        .thenComparing(Comparator.comparingInt((ResidentProfile resident) -> resident.capability(demand.capability())).reversed())
                        .thenComparing(ResidentProfile::id)).toList();
    }

}
