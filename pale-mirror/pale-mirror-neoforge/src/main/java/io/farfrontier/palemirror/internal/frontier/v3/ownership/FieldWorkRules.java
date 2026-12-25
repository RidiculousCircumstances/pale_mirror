package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldCycle;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout.CellId;
import java.util.*;
import org.drools.model.DSL;
import org.drools.model.PatternDSL;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.KieBaseBuilder;
import org.kie.api.KieBase;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.rule.FactHandle;

/** Derived, serial scope for one field. No world access or search in rule constraints. */
public final class FieldWorkRules implements AutoCloseable {
    public record Cell(CellId id, ResourceFieldCycle.Soil soil, ResourceFieldCycle.Crop crop,
            boolean accounted, boolean blocked, boolean pendingBreak, boolean sowingAdmitted) { }
    public record Occupied(CellId id) { }
    public record HarvestAdmission(boolean allowed) { }
    public record CapacityUnavailable(CellId id) { }
    /** Economic coverage is advice, never permission to spend these resources.
     * Immediate missing is already net of owned resources; never subtract coverage
     * from it again. Coverage only moderates reserve replenishment, not hunger. */
    public record Demand(long missing, long immediateMissing, long deadlineTicks, long leadTicks, int minimum, int buffer,
            int stored, int committed, int carried) {
        public Demand {
            if (missing < 0 || immediateMissing < 0 || immediateMissing > missing || deadlineTicks < 0 || leadTicks < 1 || minimum < 1 || buffer < minimum
                    || stored < 0 || committed < 0 || carried < 0) throw new IllegalArgumentException("invalid field consumer demand");
        }
        public static Demand from(long missing, long immediateMissing, long deadlineTicks, long leadTicks,
                io.farfrontier.palemirror.frontier.v3.model.ownership.OwnedCropDemand.Dispatch dispatch) {
            // Producer cargo includes departing jobs. Count their admitted
            // departures once, rather than adding them again as carried stock.
            return new Demand(missing, immediateMissing, deadlineTicks, leadTicks, dispatch.consumerBatch(), dispatch.desiredBuffer(),
                    Math.addExact(dispatch.stored(), dispatch.downstream()), dispatch.committed(), Math.max(0, dispatch.producerCargo() - dispatch.committed()));
        }
        boolean urgent() {
            long covered = (long) stored + committed + carried;
            return immediateMissing > 0 || missing > 0 && (covered < minimum || deadlineTicks <= leadTicks && covered < buffer);
        }
    }
    public enum Kind { PREPARE_OR_SOW, HARVEST }
    private record Eligible(CellId id, Kind kind) { }
    private record Priority(Kind kind) { }
    private record WorkerAt(Optional<CellId> cell) { }
    private record LocalRenewal(CellId cell) { }
    private static final class Model {
        static final KieBase BASE = create();
        private static KieBase create() {
            var cell = DSL.declarationOf(Cell.class);
            var occupied = DSL.declarationOf(Occupied.class);
            var demand = DSL.declarationOf(Demand.class);
            var admission = DSL.declarationOf(HarvestAdmission.class);
            var unsupported = DSL.declarationOf(CapacityUnavailable.class);
            var eligible = DSL.declarationOf(Eligible.class);
            var position = DSL.declarationOf(WorkerAt.class);
            return KieBaseBuilder.createKieBaseFromModel(new ModelImpl()
                .addRule(PatternDSL.rule("admitted sowing is independent of ripe crops").build(
                    PatternDSL.pattern(cell).expr("accessible empty admitted seedbed", value -> !value.blocked() && !value.pendingBreak()
                        && value.crop() == ResourceFieldCycle.Crop.ABSENT && value.soil().cultivable() && value.sowingAdmitted()),
                    DSL.not(PatternDSL.pattern(unsupported).expr("equipment capacity is backing another accepted source", cell, (held, value) -> held.id().equals(value.id()))),
                    DSL.not(PatternDSL.pattern(occupied).expr("cell reserved by another worker", cell, (held, value) -> held.id().equals(value.id()))),
                    DSL.on(cell).execute((drools, value) -> drools.logicalInsert(new Eligible(value.id(), Kind.PREPARE_OR_SOW)))))
                .addRule(PatternDSL.rule("harvest needs current crop demand").build(
                    PatternDSL.pattern(cell).expr("unaccounted accessible ripe crop", value -> !value.blocked() && !value.pendingBreak()
                        && value.crop() == ResourceFieldCycle.Crop.MATURE && !value.accounted()),
                    PatternDSL.pattern(demand).expr("consumer demand", value -> value.missing() > 0),
                    PatternDSL.pattern(admission).expr("accepted crop production request", HarvestAdmission::allowed),
                    DSL.not(PatternDSL.pattern(unsupported).expr("harvest preserves remaining source backing", cell, (held, value) -> held.id().equals(value.id()))),
                    DSL.not(PatternDSL.pattern(occupied).expr("cell reserved by another worker", cell, (held, value) -> held.id().equals(value.id()))),
                    DSL.on(cell).execute((drools, value) -> drools.logicalInsert(new Eligible(value.id(), Kind.HARVEST)))))
                .addRule(PatternDSL.rule("collect uncovered near-term consumer batch before further investment").build(
                    PatternDSL.pattern(demand).expr("uncovered recipe or replenishment deadline", Demand::urgent),
                    DSL.execute(drools -> drools.logicalInsert(new Priority(Kind.HARVEST)))))
                .addRule(PatternDSL.rule("finish admitted local renewal before leaving for another crop").build(
                    PatternDSL.pattern(eligible).expr("independent renewal", value -> value.kind() == Kind.PREPARE_OR_SOW),
                    PatternDSL.pattern(position).expr("already at this seedbed", eligible, (at, work) -> at.cell().filter(work.id()::equals).isPresent()),
                    DSL.on(eligible).execute((drools, value) -> drools.logicalInsert(new LocalRenewal(value.id()))))));
        }
    }
    public static void prepare() { Objects.requireNonNull(Model.BASE); }
    private final KieSession session = Model.BASE.newKieSession();
    private final Map<CellId, Cell> cells = new HashMap<>();
    private final Map<CellId, FactHandle> cellHandles = new HashMap<>(), occupiedHandles = new HashMap<>();
    private final Map<CellId, FactHandle> unsupportedHandles = new HashMap<>();
    private Demand demand;
    private FactHandle demandHandle;
    private HarvestAdmission admission;
    private FactHandle admissionHandle;
    private Map<CellId, Kind> eligible = Map.of();
    private Optional<Kind> preferred = Optional.empty();
    private WorkerAt workerAt;
    private FactHandle positionHandle;
    private String selectionReason = "NONE";
    private long updates;
    private boolean closed;
    public Map<CellId, Kind> update(List<Cell> projected, Demand nextDemand, Set<CellId> occupied) {
        return update(projected, nextDemand, occupied, true);
    }
    public Map<CellId, Kind> update(List<Cell> projected, Demand nextDemand, Set<CellId> occupied, boolean harvestAdmitted) {
        return update(projected, nextDemand, occupied, harvestAdmitted, Set.of());
    }
    public Map<CellId, Kind> update(List<Cell> projected, Demand nextDemand, Set<CellId> occupied, boolean harvestAdmitted, Set<CellId> unsupported) {
        if (closed) throw new IllegalStateException("field rules closed");
        boolean changed = false;
        for (var id : new HashSet<>(unsupportedHandles.keySet())) if (!unsupported.contains(id)) { session.delete(unsupportedHandles.remove(id)); changed = true; }
        for (var id : unsupported) if (!unsupportedHandles.containsKey(id)) { unsupportedHandles.put(id, session.insert(new CapacityUnavailable(id))); changed = true; }
        var nextAdmission = new HarvestAdmission(harvestAdmitted);
        if (!nextAdmission.equals(admission)) {
            if (admissionHandle == null) admissionHandle = session.insert(nextAdmission); else session.update(admissionHandle, nextAdmission);
            admission = nextAdmission; changed = true;
        }
        var ids = new HashSet<CellId>();
        for (var cell : projected) {
            if (!ids.add(cell.id())) throw new IllegalArgumentException("duplicate field cell fact");
            if (!cell.equals(cells.get(cell.id()))) {
                var handle = cellHandles.get(cell.id());
                if (handle == null) cellHandles.put(cell.id(), session.insert(cell)); else session.update(handle, cell);
                cells.put(cell.id(), cell); changed = true;
            }
        }
        for (var id : new HashSet<>(cells.keySet())) if (!ids.contains(id)) {
            session.delete(cellHandles.remove(id)); cells.remove(id); changed = true;
        }
        for (var id : new HashSet<>(occupiedHandles.keySet())) if (!occupied.contains(id)) {
            session.delete(occupiedHandles.remove(id)); changed = true;
        }
        for (var id : occupied) if (!occupiedHandles.containsKey(id)) { occupiedHandles.put(id, session.insert(new Occupied(id))); changed = true; }
        if (!nextDemand.equals(demand)) {
            if (demandHandle == null) demandHandle = session.insert(nextDemand); else session.update(demandHandle, nextDemand);
            demand = nextDemand; changed = true;
        }
        if (changed) {
            session.fireAllRules(); updates++;
            var next = new HashMap<CellId, Kind>();
            for (var fact : session.getObjects(Eligible.class::isInstance)) {
                var value = (Eligible) fact;
                if (next.put(value.id(), value.kind()) != null) throw new IllegalStateException("conflicting cell eligibility");
            }
            eligible = Map.copyOf(next);
            preferred = session.getObjects(Priority.class::isInstance).stream().map(value -> ((Priority) value).kind()).findFirst();
        }
        return eligible;
    }
    public long updates() { return updates; }
    public Optional<Kind> preferred() { return preferred; }
    public String selectionReason() { return selectionReason; }
    /** Consume the derived preference before spatial ranking, with all other
     * admitted work still available when the preferred kind has no target. */
    public Optional<io.farfrontier.palemirror.frontier.v3.model.ResourceFieldWorkTarget> select(
            ResourceFieldCycle cycle, io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor origin) {
        if (closed) throw new IllegalStateException("field rules closed");
        var at = new WorkerAt(cycle.layout().cells().stream().filter(cell -> cell.workstation().equals(origin)
                && eligible.get(cell.id()) == Kind.PREPARE_OR_SOW).map(cell -> cell.id()).findFirst());
        if (!at.equals(workerAt)) {
            if (positionHandle == null) positionHandle = session.insert(at); else session.update(positionHandle, at);
            workerAt = at; session.fireAllRules(); updates++;
        }
        // Complete an already reached seedbed (including immediate resowing
        // after harvest) even under sustained shortage. This avoids starving
        // renewal whenever deliveries continuously drain the consumer buffer.
        var local = session.getObjects(LocalRenewal.class::isInstance).stream().map(value -> ((LocalRenewal) value).cell())
                .filter(id -> cycle.workAvailable(id)).findFirst();
        if (local.isPresent()) { selectionReason = "LOCAL_RENEWAL"; return Optional.of(cycle.target(local.orElseThrow())); }
        var urgent = preferred.isEmpty() ? OptionalInt.empty() : cycle.nextWorkSlot(origin,
                index -> preferred.filter(kind -> kind == eligible.get(cycle.layout().cells().get(index).id())).isPresent());
        var selected = urgent.isPresent() ? urgent : cycle.nextWorkSlot(origin, index -> eligible.containsKey(cycle.layout().cells().get(index).id()));
        selectionReason = urgent.isPresent() ? "UNCOVERED_CONSUMER_BATCH" : selected.isPresent() ? "SPATIAL" : "NONE";
        return selected.isPresent() ? Optional.of(cycle.target(cycle.layout().cells().get(selected.getAsInt()).id())) : Optional.empty();
    }
    @Override public void close() { if (!closed) { closed = true; session.dispose(); } }
}
