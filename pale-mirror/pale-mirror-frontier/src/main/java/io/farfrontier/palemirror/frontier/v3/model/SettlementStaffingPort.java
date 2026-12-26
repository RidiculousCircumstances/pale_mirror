package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Family-owned staffing demand. The common allocator cannot inspect family phases or recipes. */
public interface SettlementStaffingPort {
    ResidentWorkKind kind();
    HumanCapability capability();
    Demand assess(FrontierWorldState state, SubjectId settlement, SettlementLabourRules.Entry rules, long atTick);

    /** A yieldable offer can be withdrawn while the job retains ownership.
     * An optional map declares eligible residents and expected ticks to output.
     * It ranks new offers within the family. Current jobs retain their release conditions. */
    record Demand(ResidentWorkKind kind, HumanCapability capability, int targetWorkers,
                  int minimumLocalStaff, int priority, Set<SubjectId> retainedWorkers, Set<SubjectId> yieldableOffers,
                  Optional<Map<SubjectId, Long>> timeToOutput) {
        public Demand(ResidentWorkKind kind, HumanCapability capability, int targetWorkers, int minimumLocalStaff,
                int priority, Set<SubjectId> retainedWorkers) {
            this(kind, capability, targetWorkers, minimumLocalStaff, priority, retainedWorkers, Set.of());
        }
        public Demand(ResidentWorkKind kind, HumanCapability capability, int targetWorkers, int minimumLocalStaff,
                int priority, Set<SubjectId> retainedWorkers, Set<SubjectId> yieldableOffers) {
            this(kind, capability, targetWorkers, minimumLocalStaff, priority, retainedWorkers, yieldableOffers, Optional.empty());
        }
        public Demand {
            Objects.requireNonNull(kind); Objects.requireNonNull(capability);
            retainedWorkers = Set.copyOf(retainedWorkers); yieldableOffers = Set.copyOf(yieldableOffers);
            timeToOutput = timeToOutput.map(Map::copyOf);
            if (timeToOutput.stream().flatMap(ticks -> ticks.values().stream()).anyMatch(ticks -> ticks < 0))
                throw new IllegalArgumentException("invalid expected completion time");
            if (targetWorkers < 0 || targetWorkers > ResidentWorkPermissions.MAX_WORKERS_PER_KIND
                    || minimumLocalStaff < 0 || minimumLocalStaff > targetWorkers || priority < 1 || priority > 255
                    || retainedWorkers.size() > ResidentWorkPermissions.MAX_WORKERS_PER_KIND || !retainedWorkers.containsAll(yieldableOffers))
                throw new IllegalArgumentException("invalid family staffing demand");
        }
        boolean eligible(SubjectId worker) {
            return timeToOutput.isEmpty() || timeToOutput.orElseThrow().containsKey(worker);
        }
        /** Whether this trade can use the resident at all. */
        public boolean accepts(SubjectId worker) { return eligible(worker); }
        long completionTime(SubjectId worker) {
            return timeToOutput.map(ticks -> ticks.get(worker)).orElse(0L);
        }
    }
}
