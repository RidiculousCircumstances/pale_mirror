package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Existing climate/stage cadence, owned by Cultivation rather than a worker or native random tick. */
public final class CultivationGrowth {
    private CultivationGrowth() { }
    public record Cell(ResourceFieldWorkTarget target, ResourceFieldCycle.CellState before, ResourceFieldCycle.CellState after) {
        public Cell { Objects.requireNonNull(target); Objects.requireNonNull(before); Objects.requireNonNull(after); }
    }
    public record Advanced(long expectedTick, long tick, List<Cell> cells) implements CultivationOwnerState.Change {
        public Advanced {
            cells = List.copyOf(cells);
            if (expectedTick < 0 || tick <= expectedTick || cells.size() > ResourceSiteState.MAX_SITES * ResourceFieldLayout.MAX_CELLS)
                throw new IllegalArgumentException("invalid field biological boundary");
        }
        public CultivationOwnerState apply(CultivationOwnerState state) {
            if (state.plantTick() != expectedTick) throw new IllegalArgumentException("field biology lost its clock predecessor");
            var fields = state.fields(); var surfaces = new HashMap<>(state.surfaces()); var seen = new HashSet<CellMutationKey>();
            for (var cell : cells) {
                var site = cell.target().siteId(); var cycle = fields.cycle(site); var surface = surfaces.get(site);
                if (!seen.add(ResourceSiteState.mutationKey(site, cell.target().cellId())) || !cell.target().current(cycle) || !cell.before().equals(cycle.cell(cell.target().cellId()))
                        || surface == null || !surface.saved().containsKey(cell.target().cellId())
                        || protectedCell(state, cell.target()) || !cell.after().equals(cycle.observedGrowth(cell.target().cellId(), ResourceFieldPhysicalSurface.Condition.of(cell.after())).cell(cell.target().cellId())))
                    throw new IllegalArgumentException("field growth lost its current unoccupied plant");
                cycle = cycle.observedGrowth(cell.target().cellId(), ResourceFieldPhysicalSurface.Condition.of(cell.after()));
                fields = fields.replace(fields.site(site), cycle);
                // Keep the actual native predecessor; growth creates no work or stock.
                surfaces.put(site, surface.changed(cycle, cell.target().cellId(), false));
            }
            return new CultivationOwnerState(state.owner(), Math.incrementExact(state.revision()), state.landRevision(), fields, state.grants(), state.pending(),
                    state.nextReviewTick(), state.workSequence(), state.jobs(), surfaces, tick);
        }
    }
    /** Only an already accepted age is acknowledged; this has no resource consequence. */
    public record Presented(ResourceFieldWorkTarget target, ResourceFieldPhysicalSurface.Condition predecessor,
            ResourceFieldPhysicalSurface.Condition actual) implements CultivationOwnerState.Change {
        public Presented { Objects.requireNonNull(target); Objects.requireNonNull(predecessor); Objects.requireNonNull(actual); }
        public CultivationOwnerState apply(CultivationOwnerState state) {
            var site = target.siteId(); var cycle = state.fields().cycle(site); var source = state.surfaces().get(site);
            if (source == null || !source.permitsNative(cycle,target.cellId()) || !target.current(cycle) || !predecessor.equals(source.saved().get(target.cellId()))
                    || !actual.equals(ResourceFieldPhysicalSurface.Condition.of(cycle.cell(target.cellId()))) || actual.equals(predecessor) || !actual.equalsOrGrowsFrom(predecessor)
                    || protectedCell(state, target)) throw new IllegalArgumentException("field age presentation lost its accepted same-plant result");
            var surfaces = new HashMap<>(state.surfaces()); surfaces.put(site, source.changed(cycle, target.cellId(), true));
            return new CultivationOwnerState(state.owner(), Math.incrementExact(state.revision()), state.landRevision(), state.fields(), state.grants(), state.pending(),
                    state.nextReviewTick(), state.workSequence(), state.jobs(), surfaces, state.plantTick());
        }
    }
    public static boolean protectedCell(CultivationOwnerState state, ResourceFieldWorkTarget target) {
        return state.jobs().values().stream().flatMap(job -> job.work().stream()).anyMatch(work -> work.target().siteId().equals(target.siteId())
                && work.target().cellId().equals(target.cellId()) && work.execution().isPresent());
    }
    public static Optional<Advanced> advance(FrontierBootstrap bootstrap, CultivationOwnerState state, long atTick) {
        return advance(bootstrap, state, atTick, Map.of());
    }
    public static Optional<Advanced> advance(FrontierBootstrap bootstrap, CultivationOwnerState state, long atTick,
            Map<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region,
            io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain> surveys) {
        long interval = bootstrap.ruleset().cadence().resourceGrowthStageInterval();
        long tick = Math.floorDiv(atTick, interval) * interval;
        if (tick <= state.plantTick()) return Optional.empty();
        var cells = new ArrayList<Cell>();
        for (var entry : state.fields().cycles().entrySet()) {
            var cycle = entry.getValue(); var source = state.surfaces().get(entry.getKey()); if (source == null) continue;
            for (var cell : cycle.layout().cells()) {
                var before = cycle.cell(cell.id()); var target = cycle.target(cell.id());
                if (before.soil() != ResourceFieldCycle.Soil.FARMLAND || before.crop() != ResourceFieldCycle.Crop.GROWING || protectedCell(state, target)
                        || !source.saved().containsKey(cell.id())) continue;
                // Loading freezes the physical predecessor, not biological time.
                // SurfacePresented rejects an overtaken age and the source loader
                // reprojects from the same saved preimage using the current plant.
                long stages = FieldAgronomy.growthStagesBetween(bootstrap, cell.crop(), state.plantTick(), tick, surveys);
                var grown = cycle;
                for (long n = 0; n < Math.min(stages, ResourceSiteLifecycle.MATURE_STAGE - before.growthStage()); n++) grown = grown.advanceGrowth(cell.id());
                if (grown != cycle) cells.add(new Cell(target, before, grown.cell(cell.id())));
            }
        }
        return Optional.of(new Advanced(state.plantTick(), tick, cells));
    }
}
