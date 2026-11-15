package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Positive saved native predecessor of one field. The cycle owns biology;
 * this bounded footprint only controls COLD use and before-exposure projection.
 * Missing entries supply no authority over a foreign/obstructed cell. */
public record CultivationSurface(long generation, long layoutRevision,
        Map<ResourceFieldLayout.CellId, ResourceFieldPhysicalSurface.Condition> saved,
        Set<ResourceFieldLayout.ChunkColumn> pending, Set<ResourceFieldLayout.ChunkColumn> loading, boolean cold) {
    public CultivationSurface {
        saved = Map.copyOf(saved); pending = Set.copyOf(pending); loading = Set.copyOf(loading);
        if (generation < 1 || layoutRevision < 1 || saved.size() > ResourceFieldLayout.MAX_CELLS
                || pending.size() > ResourceFieldLayout.MAX_CELLS || loading.size() > ResourceFieldLayout.MAX_CELLS || cold && !loading.isEmpty())
            throw new IllegalArgumentException("field surface lost its bounded saved generation or load freeze");
    }
    public void require(ResourceFieldCycle cycle) {
        if (cycle.layout().revision() != layoutRevision || !cycle.layout().occupiedChunks().containsAll(pending) || !cycle.layout().occupiedChunks().containsAll(loading)
                || !cycle.layout().cells().stream().map(ResourceFieldLayout.Cell::id).collect(java.util.stream.Collectors.toSet()).containsAll(saved.keySet()))
            throw new IllegalArgumentException("field surface belongs to another layout");
    }
    public boolean permitsCold(ResourceFieldCycle cycle, ResourceFieldLayout.CellId cell) {
        require(cycle); return cold && saved.containsKey(cell);
    }
    /** Freeze once before any current column becomes exposed. Prepared COLD
     * consequences retain their generation and may finish during the freeze. */
    public CultivationSurface beginLoad(ResourceFieldCycle cycle, ResourceFieldLayout.ChunkColumn column) {
        require(cycle);
        if (!cycle.layout().occupiedChunks().contains(column)) throw new IllegalArgumentException("foreign field load column");
        var next = new HashSet<>(loading); next.add(column);
        return new CultivationSurface(generation, layoutRevision, saved, pending, next, false);
    }
    /** The native loader supplies the exact image it projected while this
     * column was frozen. No stock or soil work is created by presentation. */
    public CultivationSurface loaded(ResourceFieldCycle cycle, ResourceFieldLayout.ChunkColumn column,
            Map<ResourceFieldLayout.CellId, ResourceFieldPhysicalSurface.Condition> presented, Set<ResourceFieldLayout.CellId> conflicts) {
        require(cycle);
        if (!loading.contains(column) || presented.entrySet().stream().anyMatch(entry -> !cycle.layout().cellsIn(column).stream().anyMatch(cell -> cell.id().equals(entry.getKey()))
                || !entry.getValue().equals(ResourceFieldPhysicalSurface.Condition.of(cycle.cell(entry.getKey())))
                    && !(ResourceFieldPhysicalSurface.Condition.of(cycle.cell(entry.getKey())).equals(saved.get(entry.getKey()))
                        && entry.getValue().equalsOrGrowsFrom(saved.get(entry.getKey())))))
            throw new IllegalArgumentException("field load lost its frozen complete postimage");
        var expected = new HashSet<>(saved.keySet()); expected.retainAll(cycle.layout().cellsIn(column).stream().map(ResourceFieldLayout.Cell::id).toList());
        if (!expected.containsAll(conflicts) || !Collections.disjoint(presented.keySet(), conflicts)) throw new IllegalArgumentException("foreign field conflict outside its saved footprint");
        expected.removeAll(conflicts);
        if (!presented.keySet().equals(expected)) throw new IllegalArgumentException("field load omitted part of its owned footprint");
        var image = new HashMap<>(saved); conflicts.forEach(image::remove); image.putAll(presented); var todo = new HashSet<>(pending); todo.remove(column); var loads = new HashSet<>(loading); loads.remove(column);
        return new CultivationSurface(generation, layoutRevision, image, todo, loads, false);
    }
    public CultivationSurface changed(ResourceFieldCycle cycle, ResourceFieldLayout.CellId cell, boolean nativeEffect) {
        require(cycle); var image = new HashMap<>(saved); var column = ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(cell));
        if (nativeEffect) {
            // A retained completed HOT effect may drain during the load freeze.
            // CellObserved separately forbids fresh observations in that column.
            if (cold) throw new IllegalArgumentException("native field effect precedes its source exposure");
            var current = cycle.cell(cell);
            if (current.soil() == ResourceFieldCycle.Soil.OBSTRUCTED || current.crop() == ResourceFieldCycle.Crop.OBSTRUCTED) image.remove(cell);
            else image.put(cell, ResourceFieldPhysicalSurface.Condition.of(current));
        } else if (!saved.containsKey(cell)) throw new IllegalArgumentException("COLD field effect has no saved owned predecessor");
        var todo = new HashSet<>(pending);
        boolean differs = cycle.layout().cellsIn(column).stream().filter(value -> image.containsKey(value.id()))
                .anyMatch(value -> !image.get(value.id()).equals(ResourceFieldPhysicalSurface.Condition.of(cycle.cell(value.id()))));
        if (differs) todo.add(column); else todo.remove(column);
        return new CultivationSurface(generation, layoutRevision, image, todo, loading, cold);
    }
}
