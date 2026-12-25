package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.FieldWorkRules;
import java.util.*;
import java.util.function.Supplier;

/** One serial, yielding calculation over an immutable finite worker cohort.
 * Drools sessions and tentative choices are confined to this calculation lane. */
public final class FrontierV3FieldSelections {
    public static final class Sessions implements AutoCloseable {
        private final Map<SubjectId, FieldWorkRules> rules = new HashMap<>();
        private boolean closed;
        synchronized Optional<Integer> advance(FrontierV3FieldSelections batch) {
            return closed ? Optional.of(0) : batch.advance(rules);
        }
        @Override public synchronized void close() {
            closed = true; rules.values().forEach(FieldWorkRules::close); rules.clear();
        }
    }
    public record Request(SubjectId actor, ResourceFieldCycle cycle, SurfaceAnchor origin,
            FieldWorkRules.Demand demand, Set<ResourceFieldLayout.CellId> occupied, boolean harvestAdmitted, Set<ResourceFieldLayout.CellId> unsupported, long harvestCellLimit) {
        public Request {
            occupied = Set.copyOf(occupied); unsupported = Set.copyOf(unsupported);
            if (harvestAdmitted ? harvestCellLimit < 2 : harvestCellLimit != 0)
                throw new IllegalArgumentException("field choice requires explicit admitted cell scope");
        }
    }
    public record Choice(Request request, Optional<ResourceFieldWorkTarget> target, int sowEligible, int harvestEligible,
            int occupied, int mature, String reason) {
        int eligible() { return sowEligible + harvestEligible; }
        boolean current(ResourceFieldCycle cycle, SurfaceAnchor origin, boolean harvestDemand,
                long harvestCellLimit, Set<ResourceFieldLayout.CellId> occupied) {
            return rejection(cycle, origin, harvestDemand, harvestCellLimit, occupied).isEmpty();
        }
        Optional<String> rejection(ResourceFieldCycle cycle, SurfaceAnchor origin, boolean harvestDemand,
                long harvestCellLimit, Set<ResourceFieldLayout.CellId> occupied) {
            if (!request.origin().equals(origin)) return Optional.of("ORIGIN_CHANGED");
            if (request.harvestAdmitted() != harvestDemand) return Optional.of("HARVEST_ADMISSION_CHANGED");
            if (target.isEmpty()) {
                if (request.harvestCellLimit() != harvestCellLimit) return Optional.of("HARVEST_CELL_SCOPE_CHANGED");
                return request.cycle() == cycle ? Optional.empty() : Optional.of("EMPTY_CHOICE_CYCLE_CHANGED");
            }
            var selected = target.orElseThrow();
            if (!selected.current(cycle)) return Optional.of("TARGET_GENERATION_CHANGED");
            if (!FieldWorkDemand.allowed(cycle, selected.cellId(), harvestDemand)) return Optional.of("CELL_DEMAND_CHANGED");
            if (cycle.expectedWorkOutcome(selected.cellId()) == ResourceFieldCycle.WorkOutcome.HARVESTED && selected.cellId().value() >= harvestCellLimit)
                return Optional.of("TARGET_OUTSIDE_HARVEST_SCOPE");
            return occupied.contains(selected.cellId()) ? Optional.of("TARGET_OCCUPIED") : Optional.empty();
        }
    }
    /** The declared seedbed under this worker is already the highest-priority
     * renewal. Other workstation layouts continue through ordinary selection. */
    public static Optional<ResourceFieldWorkTarget> localRenewal(ResourceFieldCycle cycle, SurfaceAnchor origin,
            Set<ResourceFieldLayout.CellId> occupied) {
        return cycle.layout().soilAt(origin.support())
                .filter(cell -> cell.workstation().equals(origin) && !occupied.contains(cell.id())
                        && FieldWorkDemand.allowed(cycle, cell.id(), false))
                .map(cell -> cycle.target(cell.id()));
    }
    private final List<Supplier<Request>> requests;
    private final Sessions sessions;
    private final java.util.function.Consumer<Choice> computed;
    private final Map<SubjectId, List<FieldWorkRules.Cell>> projected = new HashMap<>();
    private final Map<SubjectId, Set<ResourceFieldLayout.CellId>> tentative = new HashMap<>();
    private int next;

    public FrontierV3FieldSelections(List<Supplier<Request>> requests, Sessions sessions, java.util.function.Consumer<Choice> computed) {
        this.requests = List.copyOf(requests); this.sessions = sessions; this.computed = Objects.requireNonNull(computed);
    }
    public Optional<Integer> advance() {
        return sessions.advance(this);
    }
    private Optional<Integer> advance(Map<SubjectId, FieldWorkRules> rules) {
        if (next < requests.size()) {
            var request = requests.get(next++).get(); var cycle = request.cycle(); var site = cycle.siteId();
            var cells = projected.computeIfAbsent(site, ignored -> cycle.layout().cells().stream().map(cell -> {
                var condition = cycle.cell(cell.id());
                return new FieldWorkRules.Cell(cell.id(), condition.soil(), condition.crop(), condition.accounted(),
                        condition.workAccessBlocked(), cycle.pendingPlayerBreaks().containsKey(cell.id()), cycle.sowing().cells().contains(cell.id()));
            }).toList());
            var occupied = new HashSet<>(request.occupied()); occupied.addAll(tentative.getOrDefault(site, Set.of()));
            var selector = rules.computeIfAbsent(site, ignored -> new FieldWorkRules());
            var unsupported = new HashSet<>(request.unsupported());
            var unquoted = cells.stream().filter(cell -> cell.crop() == ResourceFieldCycle.Crop.MATURE && cell.id().value() >= request.harvestCellLimit())
                    .map(FieldWorkRules.Cell::id).toList();
            unsupported.addAll(unquoted);
            var eligible = selector.update(cells, request.demand(), occupied, request.harvestAdmitted(), unsupported);
            var target = selector.select(cycle, request.origin());
            target.ifPresent(value -> tentative.computeIfAbsent(site, ignored -> new HashSet<>()).add(value.cellId()));
            var choice = new Choice(request, target,
                    (int) eligible.values().stream().filter(kind -> kind == FieldWorkRules.Kind.PREPARE_OR_SOW).count(),
                    (int) eligible.values().stream().filter(kind -> kind == FieldWorkRules.Kind.HARVEST).count(), occupied.size(),
                    (int) cells.stream().filter(cell -> cell.crop() == ResourceFieldCycle.Crop.MATURE && !cell.accounted()).count(),
                    target.isEmpty() && request.harvestAdmitted() && !unquoted.isEmpty() ? "SOURCE_CELL_SCOPE"
                            : target.isEmpty() && !request.unsupported().isEmpty() ? "SOURCE_TOOL_CAPACITY" : selector.selectionReason());
            computed.accept(choice);
        }
        return next == requests.size() ? Optional.of(next) : Optional.empty();
    }
}
