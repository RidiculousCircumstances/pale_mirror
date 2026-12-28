package io.farfrontier.palemirror.frontier.v3.model.agriculture;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate;
import java.util.*;

/** Pure area allocation. Economics supplies output; agronomy supplies yield/time; no world, labour or stock writes. */
public final class CultivationAreaPlanner {
    public enum Land { PLANTED, RESERVE, NEW }
    public enum Reason { STABLE, DOMESTIC_RISK, OUTPUT_TARGET, DEVELOPMENT_LIMIT, SUITABLE_LAND_LIMIT, SAFE_FALLOW }
    public record Cell(BlockPosition position, Land land, int yield, long harvestAfterTicks, boolean selected, boolean preparationPending, Rate renewal) {
        /** Finite one-harvest advice declares no recurring output. */
        public Cell(BlockPosition position, Land land, int yield, long harvestAfterTicks, boolean selected, boolean preparationPending) {
            this(position, land, yield, harvestAfterTicks, selected, preparationPending, Rate.ZERO);
        }
        public Cell {
            Objects.requireNonNull(position); Objects.requireNonNull(land); Objects.requireNonNull(renewal);
            if (yield < 1 || harvestAfterTicks < 1 || selected && land == Land.NEW)
                throw new IllegalArgumentException("invalid cultivation candidate");
        }
    }
    public record Request(long desiredOutput, long safetyOutput, long horizonTicks, boolean domesticRisk, boolean safeToStop,
                          CultivationRules rules, List<Cell> cells,int maximumNewSelections, Rate minimumRenewal) {
        public Request(long desiredOutput, long safetyOutput, long horizonTicks, boolean domesticRisk, boolean safeToStop,
                CultivationRules rules, List<Cell> cells, int maximumNewSelections) {
            this(desiredOutput, safetyOutput, horizonTicks, domesticRisk, safeToStop, rules, cells, maximumNewSelections, Rate.ZERO);
        }
        public Request(long desiredOutput,long safetyOutput,long horizonTicks,boolean domesticRisk,boolean safeToStop,CultivationRules rules,List<Cell> cells) {
            this(desiredOutput,safetyOutput,horizonTicks,domesticRisk,safeToStop,rules,cells,rules.maximumNewCells());
        }
        public Request {
            Objects.requireNonNull(rules); Objects.requireNonNull(minimumRenewal); cells = List.copyOf(cells);
            if (desiredOutput < 0 || safetyOutput < 0 || !safeToStop && safetyOutput == 0 && minimumRenewal.compareTo(Rate.ZERO) == 0
                    || maximumNewSelections < 0 || maximumNewSelections > rules.maximumNewCells()
                    || horizonTicks < 1 || cells.size() > rules.maximumCells()
                    || cells.stream().map(Cell::position).distinct().count() != cells.size())
                throw new IllegalArgumentException("invalid bounded cultivation request");
        }
    }
    public record Decision(Set<BlockPosition> sow, long targetOutput, long expectedOutput, long firstHarvestAfterTicks,
                           int outstandingPreparations, Reason reason) {
        public Decision { sow = Set.copyOf(sow); Objects.requireNonNull(reason); }
    }
    public Decision plan(Request request) {
        var ordered = request.cells().stream().sorted(Comparator.comparing(Cell::land)
                .thenComparingLong(Cell::harvestAfterTicks).thenComparing(Comparator.comparingInt(Cell::yield).reversed())
                .thenComparingInt(cell -> cell.position().x()).thenComparingInt(cell -> cell.position().z())
                .thenComparingInt(cell -> cell.position().y())).toList();
        // The food owner supplies the actual restart requirement, not an arbitrary minimum cell count.
        long target = Math.max(request.desiredOutput(), request.safeToStop() ? 0 : request.safetyOutput());
        var chosen = new LinkedHashSet<BlockPosition>(); long output = 0, first = Long.MAX_VALUE;
        int pending = (int) ordered.stream().filter(Cell::preparationPending).count();
        int added = 0; boolean limited = false; var renewal = Rate.ZERO;
        for (var cell : ordered) {
            if (output >= target && renewal.compareTo(request.minimumRenewal()) >= 0) break;
            if (cell.harvestAfterTicks() > request.horizonTicks()) continue;
            // Bound this admission, not the existing queue of real till/sow work.
            // Counting that queue here hides long-term renewal demand and prevents
            // its labour/tool demand from ever reaching the staffing allocator.
            if (!cell.selected() && added >= request.maximumNewSelections()) { limited = true; continue; }
            chosen.add(cell.position()); output = Math.addExact(output, cell.yield()); renewal = renewal.plus(cell.renewal());
            first = Math.min(first, cell.harvestAfterTicks());
            if (!cell.selected()) added++;
        }
        var current = ordered.stream().filter(Cell::selected).map(Cell::position).collect(java.util.stream.Collectors.toSet());
        long currentOutput = ordered.stream().filter(Cell::selected)
                .filter(cell -> cell.harvestAfterTicks() <= request.horizonTicks()).mapToLong(Cell::yield).sum();
        var currentRenewal = ordered.stream().filter(Cell::selected).filter(cell -> cell.harvestAfterTicks() <= request.horizonTicks())
                .map(Cell::renewal).reduce(Rate.ZERO, Rate::plus);
        int deadband = Math.max(1, Math.toIntExact(Math.ceilDiv((long) current.size() * request.rules().areaDeadbandPermille(), 1000)));
        boolean stable = !request.domesticRisk() && (target != 0 || request.minimumRenewal().compareTo(Rate.ZERO) > 0)
                && output >= target && currentOutput >= target && renewal.compareTo(request.minimumRenewal()) >= 0 && currentRenewal.compareTo(request.minimumRenewal()) >= 0
                && Math.abs(chosen.size() - current.size()) < deadband;
        if (stable) {
            chosen.clear(); chosen.addAll(current);
            output = currentOutput;
            first = ordered.stream().filter(cell -> chosen.contains(cell.position()))
                    .mapToLong(Cell::harvestAfterTicks).min().orElse(Long.MAX_VALUE);
        }
        boolean used = target != 0 || request.minimumRenewal().compareTo(Rate.ZERO) > 0;
        if (request.rules().keepsFieldSown() && used) for (var cell : ordered) {
            if (cell.land() == Land.NEW || cell.harvestAfterTicks() > request.horizonTicks() || !chosen.add(cell.position())) continue;
            output = Math.addExact(output, cell.yield()); first = Math.min(first, cell.harvestAfterTicks());
        }
        var reason = stable ? Reason.STABLE : target == 0 && request.minimumRenewal().compareTo(Rate.ZERO) == 0 ? Reason.SAFE_FALLOW
                : limited ? Reason.DEVELOPMENT_LIMIT : output < target || renewal.compareTo(request.minimumRenewal()) < 0 ? Reason.SUITABLE_LAND_LIMIT
                : request.domesticRisk() ? Reason.DOMESTIC_RISK : Reason.OUTPUT_TARGET;
        return new Decision(chosen, target, output, first, pending, reason);
    }
}
