package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Saved predecessors and physical access of individual field columns. The
 * semantic field remains one owner; unrelated column handoffs do not revoke work. */
public record CultivationSurface(long generation, long layoutRevision,
        Map<ResourceFieldLayout.CellId, ResourceFieldPhysicalSurface.Condition> saved,
        Set<ResourceFieldLayout.ChunkColumn> pending, Map<ResourceFieldLayout.ChunkColumn, Column> columns,
        Map<ResourceFieldLayout.CellId, Long> savedGenerations) {
    // Geometry and access are immutable. Biology and job progress do not change
    // this validation basis; never key by a layout/surface structural hash.
    private static final ImmutableKeyedInputView<SubjectId, Boolean> VALID_LAYOUTS =
            new ImmutableKeyedInputView<>(SimulationCapacity.MAX_EXTRACTION_SITES);
    public enum Residence {
        UNOBSERVED(1), DETACHED(2), LOADING(3), NATIVE(4);
        private final int tag;
        Residence(int tag) { this.tag=tag; }
        public int wireTag() { return tag; }
        public static Residence require(int tag) {
            return switch(tag) { case 1 -> UNOBSERVED;case 2 -> DETACHED;case 3 -> LOADING;case 4 -> NATIVE;
                default -> throw new IllegalArgumentException("unknown field column residence"); };
        }
    }
    public record Column(long generation, Residence residence) {
        public Column { Objects.requireNonNull(residence);if(generation<1)throw new IllegalArgumentException("invalid field column generation"); }
    }
    public CultivationSurface {
        saved=Map.copyOf(saved);pending=Set.copyOf(pending);columns=Map.copyOf(columns);savedGenerations=Map.copyOf(savedGenerations);
        if(generation<1 || layoutRevision<1 || saved.size()>ResourceFieldLayout.MAX_CELLS
                || pending.size()>ResourceFieldLayout.MAX_CELLS || columns.size()>ResourceFieldLayout.MAX_CELLS
                || columns.values().stream().anyMatch(column -> column.generation()>generation)
                || !savedGenerations.keySet().equals(saved.keySet()) || savedGenerations.values().stream().anyMatch(value -> value < 0))
            throw new IllegalArgumentException("field source lost its bounded column generations");
    }
    public static CultivationSurface empty(ResourceFieldCycle cycle) {
        var columns=new HashMap<ResourceFieldLayout.ChunkColumn,Column>();
        cycle.layout().occupiedChunks().forEach(column -> columns.put(column,new Column(1,Residence.UNOBSERVED)));
        return new CultivationSurface(1,cycle.layout().revision(),Map.of(),Set.of(),columns,Map.of());
    }
    public void require(ResourceFieldCycle cycle) {
        VALID_LAYOUTS.get(CultivationSurface.class, cycle.siteId(), List.of(cycle.layout(), this), () -> {
            if(cycle.layout().revision()!=layoutRevision || (columns.size()!=cycle.layout().occupiedChunks().size() || !columns.keySet().containsAll(cycle.layout().occupiedChunks()))
                    || !columns.keySet().containsAll(pending)
                    || !cycle.layout().cells().stream().map(ResourceFieldLayout.Cell::id).collect(java.util.stream.Collectors.toSet()).containsAll(saved.keySet()))
                throw new IllegalArgumentException("field surface belongs to another layout");
            return true;
        });
    }
    /** Whole-field summary for diagnostics only; operation admission uses its exact cell. */
    public boolean cold() { return !columns.isEmpty() && columns.values().stream().allMatch(column -> column.residence()==Residence.DETACHED); }
    public Set<ResourceFieldLayout.ChunkColumn> loading() {
        return columns.entrySet().stream().filter(entry -> entry.getValue().residence()==Residence.LOADING)
                .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    public boolean permitsCold(ResourceFieldCycle cycle, ResourceFieldLayout.CellId cell) {
        require(cycle);var column=columns.get(ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(cell)));
        return column!=null && column.residence()==Residence.DETACHED && saved.containsKey(cell);
    }
    /** A field may grow inside a column that was captured before. Its new cells have no saved
     * image, so neither residence can admit work there until the column is read again. */
    public boolean needsObservation(ResourceFieldCycle cycle, ResourceFieldLayout.ChunkColumn column) {
        return switch (Objects.requireNonNull(columns.get(column), "field column").residence()) {
            case UNOBSERVED -> true;
            case LOADING -> false;
            case NATIVE, DETACHED -> cycle.layout().cellsIn(column).stream().anyMatch(cell -> !saved.containsKey(cell.id())
                    && cycle.cell(cell.id()).soil() != ResourceFieldCycle.Soil.OBSTRUCTED && cycle.cell(cell.id()).crop() != ResourceFieldCycle.Crop.OBSTRUCTED);
        };
    }
    public boolean permitsNative(ResourceFieldCycle cycle, ResourceFieldLayout.CellId cell) {
        require(cycle);var column=columns.get(ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(cell)));
        return column!=null && column.residence()==Residence.NATIVE;
    }
    /** A matching block age alone cannot identify a plant after harvest/re-sow. */
    public boolean samePlant(ResourceFieldCycle cycle, ResourceFieldLayout.CellId cell) {
        return Objects.equals(savedGenerations.get(cell), cycle.generation(cell));
    }
    public Optional<ResourceFieldPhysicalSurface.Condition> mergeGrowth(ResourceFieldCycle cycle, ResourceFieldLayout.CellId cell,
            ResourceFieldPhysicalSurface.Condition observed) {
        return samePlant(cycle, cell) ? ResourceFieldPhysicalSurface.Condition.of(cycle.cell(cell)).mergeGrowth(observed, saved.get(cell)) : Optional.empty();
    }
    public CultivationSurface relayout(ResourceFieldCycle cycle) {
        long nextGeneration=Math.incrementExact(generation);var next=new HashMap<ResourceFieldLayout.ChunkColumn,Column>();
        cycle.layout().occupiedChunks().forEach(column -> next.put(column,columns.getOrDefault(column,new Column(nextGeneration,Residence.UNOBSERVED))));
        var ids=cycle.layout().cells().stream().map(ResourceFieldLayout.Cell::id).collect(java.util.stream.Collectors.toSet());
        var image=new HashMap<>(saved);image.keySet().retainAll(ids);var todo=new HashSet<>(pending);todo.retainAll(next.keySet());
        var plants=new HashMap<>(savedGenerations);plants.keySet().retainAll(ids);
        return new CultivationSurface(nextGeneration,cycle.layout().revision(),image,todo,next,plants);
    }
    public CultivationSurface beginLoad(ResourceFieldCycle cycle, ResourceFieldLayout.ChunkColumn column) {
        require(cycle);var before=columns.get(column);
        if(before==null || before.residence()==Residence.LOADING)throw new IllegalArgumentException("foreign or repeated field column load");
        var next=new HashMap<>(columns);next.put(column,new Column(before.generation(),Residence.LOADING));
        return new CultivationSurface(generation,layoutRevision,saved,pending,next,savedGenerations);
    }
    /** Compare only the column involved in a native handoff, including its saved image. */
    public boolean sameColumn(CultivationSurface other, ResourceFieldCycle cycle, ResourceFieldLayout.ChunkColumn column) {
        if(other==null || layoutRevision!=other.layoutRevision || !Objects.equals(columns.get(column),other.columns.get(column))
                || pending.contains(column)!=other.pending.contains(column))return false;
        for(var cell:cycle.layout().cellsIn(column))if(!Objects.equals(saved.get(cell.id()),other.saved.get(cell.id()))
                || !Objects.equals(savedGenerations.get(cell.id()),other.savedGenerations.get(cell.id())))return false;
        return true;
    }
    public CultivationSurface loaded(ResourceFieldCycle cycle, ResourceFieldLayout.ChunkColumn column,
            Map<ResourceFieldLayout.CellId,ResourceFieldPhysicalSurface.Condition> presented,Set<ResourceFieldLayout.CellId> conflicts) {
        require(cycle);var beforeColumn=columns.get(column);
        if(beforeColumn==null || beforeColumn.residence()!=Residence.LOADING
                || presented.entrySet().stream().anyMatch(entry -> cycle.layout().cellsIn(column).stream().noneMatch(cell -> cell.id().equals(entry.getKey()))
                    || !entry.getValue().equals(ResourceFieldPhysicalSurface.Condition.of(cycle.cell(entry.getKey())))
                        && mergeGrowth(cycle,entry.getKey(),entry.getValue()).filter(entry.getValue()::equals).isEmpty()))
            throw new IllegalArgumentException("field load lost its frozen column postimage");
        var expected=new HashSet<>(saved.keySet());expected.retainAll(cycle.layout().cellsIn(column).stream().map(ResourceFieldLayout.Cell::id).toList());
        if(!expected.containsAll(conflicts) || !Collections.disjoint(presented.keySet(),conflicts))throw new IllegalArgumentException("foreign field conflict");
        expected.removeAll(conflicts);if(!presented.keySet().equals(expected))throw new IllegalArgumentException("field load omitted its owned column footprint");
        var image=new HashMap<>(saved);conflicts.forEach(image::remove);image.putAll(presented);
        var plants=new HashMap<>(savedGenerations);conflicts.forEach(plants::remove);
        presented.keySet().forEach(cell -> plants.put(cell,cycle.generation(cell)));
        var todo=new HashSet<>(pending);todo.remove(column);var next=new HashMap<>(columns);
        next.put(column,new Column(beforeColumn.generation(),Residence.NATIVE));
        return new CultivationSurface(generation,layoutRevision,image,todo,next,plants);
    }
    public CultivationSurface captured(ResourceFieldCycle cycle, ResourceFieldLayout.ChunkColumn column,
            Map<ResourceFieldLayout.CellId,ResourceFieldPhysicalSurface.Condition> image) {
        var plants=new HashMap<ResourceFieldLayout.CellId,Long>();image.keySet().forEach(cell -> plants.put(cell,cycle.generation(cell)));
        return captured(cycle,column,image,plants,Residence.DETACHED);
    }
    public CultivationSurface captured(ResourceFieldCycle cycle, ResourceFieldLayout.ChunkColumn column,
            Map<ResourceFieldLayout.CellId,ResourceFieldPhysicalSurface.Condition> image, Map<ResourceFieldLayout.CellId,Long> plants, Residence residence) {
        if(residence!=Residence.DETACHED && residence!=Residence.NATIVE)throw new IllegalArgumentException("capture has no source custody");
        require(cycle);long nextGeneration=Math.incrementExact(generation);var next=new HashMap<>(columns);
        next.put(column,new Column(nextGeneration,residence));
        var todo=new HashSet<>(pending);todo.remove(column);
        for(var cell:cycle.layout().cellsIn(column))if(image.containsKey(cell.id()) && (!image.get(cell.id()).equals(ResourceFieldPhysicalSurface.Condition.of(cycle.cell(cell.id())))
                || !Objects.equals(plants.get(cell.id()),cycle.generation(cell.id()))))todo.add(column);
        return new CultivationSurface(nextGeneration,layoutRevision,image,todo,next,plants);
    }
    /** Biological time retains native preimages and reconciles each affected column once. */
    CultivationSurface growthChanged(ResourceFieldCycle cycle, Set<ResourceFieldLayout.CellId> cells) {
        require(cycle);
        var touched = new HashSet<ResourceFieldLayout.ChunkColumn>();
        for (var cell : cells) touched.add(ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(cell)));
        var todo = new HashSet<>(pending);
        for (var column : touched) reconcileColumn(cycle, column, saved, savedGenerations, todo);
        return todo.equals(pending) ? this : new CultivationSurface(generation, layoutRevision, saved, todo, columns, savedGenerations);
    }
    public CultivationSurface changed(ResourceFieldCycle cycle, ResourceFieldLayout.CellId cell, boolean nativeEffect) {
        require(cycle);var image=new HashMap<>(saved);var plants=new HashMap<>(savedGenerations);var column=ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(cell));
        if(nativeEffect) {
            if(columns.get(column).residence()==Residence.DETACHED)throw new IllegalArgumentException("native field effect precedes column exposure");
            var current=cycle.cell(cell);
            if(current.soil()==ResourceFieldCycle.Soil.OBSTRUCTED || current.crop()==ResourceFieldCycle.Crop.OBSTRUCTED) { image.remove(cell);plants.remove(cell); }
            else { image.put(cell,ResourceFieldPhysicalSurface.Condition.of(current));plants.put(cell,cycle.generation(cell)); }
        } else if(!saved.containsKey(cell))throw new IllegalArgumentException("canonical field effect has no saved predecessor");
        var todo=new HashSet<>(pending);
        reconcileColumn(cycle, column, image, plants, todo);
        return new CultivationSurface(generation,layoutRevision,image,todo,columns,plants);
    }

    private static void reconcileColumn(ResourceFieldCycle cycle, ResourceFieldLayout.ChunkColumn column,
            Map<ResourceFieldLayout.CellId, ResourceFieldPhysicalSurface.Condition> image,
            Map<ResourceFieldLayout.CellId, Long> plants, Set<ResourceFieldLayout.ChunkColumn> todo) {
        boolean differs=cycle.layout().cellsIn(column).stream().filter(value -> image.containsKey(value.id()))
                .anyMatch(value -> !image.get(value.id()).equals(ResourceFieldPhysicalSurface.Condition.of(cycle.cell(value.id())))
                    || !Objects.equals(plants.get(value.id()),cycle.generation(value.id())));
        if(differs)todo.add(column);else todo.remove(column);
    }
}
