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
    public record HarvestDemand(boolean requested) { }
    public enum Kind { PREPARE_OR_SOW, HARVEST }
    private record Eligible(CellId id, Kind kind) { }
    private static final class Model {
        static final KieBase BASE = create();
        private static KieBase create() {
            var cell = DSL.declarationOf(Cell.class);
            var occupied = DSL.declarationOf(Occupied.class);
            var demand = DSL.declarationOf(HarvestDemand.class);
            return KieBaseBuilder.createKieBaseFromModel(new ModelImpl()
                .addRule(PatternDSL.rule("admitted sowing is independent of ripe crops").build(
                    PatternDSL.pattern(cell).expr("accessible empty admitted seedbed", value -> !value.blocked() && !value.pendingBreak()
                        && value.crop() == ResourceFieldCycle.Crop.ABSENT && value.soil().cultivable() && value.sowingAdmitted()),
                    DSL.not(PatternDSL.pattern(occupied).expr("cell reserved by another worker", cell, (held, value) -> held.id().equals(value.id()))),
                    DSL.on(cell).execute((drools, value) -> drools.logicalInsert(new Eligible(value.id(), Kind.PREPARE_OR_SOW)))))
                .addRule(PatternDSL.rule("harvest needs current crop demand").build(
                    PatternDSL.pattern(cell).expr("unaccounted accessible ripe crop", value -> !value.blocked() && !value.pendingBreak()
                        && value.crop() == ResourceFieldCycle.Crop.MATURE && !value.accounted()),
                    PatternDSL.pattern(demand).expr("consumer demand", HarvestDemand::requested),
                    DSL.not(PatternDSL.pattern(occupied).expr("cell reserved by another worker", cell, (held, value) -> held.id().equals(value.id()))),
                    DSL.on(cell).execute((drools, value) -> drools.logicalInsert(new Eligible(value.id(), Kind.HARVEST))))));
        }
    }
    public static void prepare() { Objects.requireNonNull(Model.BASE); }
    private final KieSession session = Model.BASE.newKieSession();
    private final Map<CellId, Cell> cells = new HashMap<>();
    private final Map<CellId, FactHandle> cellHandles = new HashMap<>(), occupiedHandles = new HashMap<>();
    private HarvestDemand demand;
    private FactHandle demandHandle;
    private Map<CellId, Kind> eligible = Map.of();
    private long updates;
    private boolean closed;
    public Map<CellId, Kind> update(List<Cell> projected, HarvestDemand nextDemand, Set<CellId> occupied) {
        if (closed) throw new IllegalStateException("field rules closed");
        boolean changed = false;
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
        }
        return eligible;
    }
    public long updates() { return updates; }
    @Override public void close() { if (!closed) { closed = true; session.dispose(); } }
}
