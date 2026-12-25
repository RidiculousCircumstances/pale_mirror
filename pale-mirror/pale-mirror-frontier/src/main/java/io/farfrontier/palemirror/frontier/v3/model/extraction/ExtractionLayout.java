package io.farfrontier.palemirror.frontier.v3.model.extraction;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;

/** A finite authored 3D deposit. Dependencies open safe fronts, not a per-actor route cursor. */
public final class ExtractionLayout {
    private final List<Cell> cells;
    private final Map<BlockPosition, BlockExtraction.Block> fixedBlocks;
    private final List<SurfaceAnchor> accessSurfaces;
    private final SurfaceAnchor entrance;
    public record StorageSocket(BlockPosition position) {
        public StorageSocket { Objects.requireNonNull(position); }
    }
    private final Optional<StorageSocket> storageSocket;
    private final SurfaceAnchor storagePort;
    private final Map<BlockPosition, Long> infrastructureIds;
    /** Natural substrate/volume declarations, not protected infrastructure or another depletion ledger. */
    private final Map<BlockPosition, BlockExtraction.Block> terrainSupports;
    private final Map<BlockPosition, Long> terrainIds;
    // Derived once from this immutable declaration; not durable state or a history cache.
    private final Map<Long, Cell> cellsById;
    private final Map<Region, Set<BlockPosition>> worksitePositions;
    private final io.farfrontier.palemirror.frontier.v3.model.geometry.HorizontalBlockExtent horizontalExtent;
    private final Map<BlockPosition, Cell> cellsByPosition;
    private final Set<String> outputKinds;
    private final Map<BlockExtraction.Definition, List<Long>> materialCells;
    public static final int MAX_CELLS = 8_192;
    public ExtractionLayout(List<Cell> cells, Map<BlockPosition, BlockExtraction.Block> fixedBlocks,
            List<SurfaceAnchor> accessSurfaces, SurfaceAnchor entrance, BlockPosition container, SurfaceAnchor storagePort) {
        this(cells, fixedBlocks, accessSurfaces, entrance, container, storagePort, initialInfrastructureIds(fixedBlocks));
    }
    private static Map<BlockPosition, Long> initialInfrastructureIds(Map<BlockPosition, BlockExtraction.Block> blocks) {
        var ids = new LinkedHashMap<BlockPosition, Long>();
        for (var position : blocks.keySet().stream().sorted(Comparator.comparingInt(BlockPosition::x)
                .thenComparingInt(BlockPosition::y).thenComparingInt(BlockPosition::z)).toList()) ids.put(position, ids.size() + 1L);
        return Map.copyOf(ids);
    }
    public record Cell(long id, BlockPosition source, SurfaceAnchor workstation,
                       BlockExtraction.Definition definition, Set<Long> prerequisites) {
        public Cell {
            Objects.requireNonNull(source); Objects.requireNonNull(workstation); Objects.requireNonNull(definition);
            prerequisites = Set.copyOf(prerequisites);
            if (id < 1 || prerequisites.size() > 16 || prerequisites.stream().anyMatch(value -> value < 1 || value >= id))
                throw new IllegalArgumentException("extraction dependencies must name earlier declared source cells");
            BlockPosition feet = workstation.support().offset(0, 1, 0);
            if (Math.abs(source.x() - feet.x()) + Math.abs(source.z() - feet.z()) > 1
                    || !io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN
                        .contains(workstation, source) || source.equals(workstation.support()))
                throw new IllegalArgumentException("extraction source has no adjacent supported work position");
        }
    }
    public ExtractionLayout(List<Cell> cells, Map<BlockPosition, BlockExtraction.Block> fixedBlocks,
                            List<SurfaceAnchor> accessSurfaces, SurfaceAnchor entrance,
                            BlockPosition container, SurfaceAnchor storagePort,
                            Map<BlockPosition, Long> infrastructureIds) {
        this(cells, fixedBlocks, accessSurfaces, entrance, container, storagePort, infrastructureIds, Map.of());
    }
    public ExtractionLayout(List<Cell> cells, Map<BlockPosition, BlockExtraction.Block> fixedBlocks,
                            List<SurfaceAnchor> accessSurfaces, SurfaceAnchor entrance,
                            BlockPosition container, SurfaceAnchor storagePort,
                            Map<BlockPosition, Long> infrastructureIds,
                            Map<BlockPosition, BlockExtraction.Block> terrainSupports) {
        this(cells, fixedBlocks, accessSurfaces, entrance, container, storagePort, infrastructureIds,
                terrainSupports, initialInfrastructureIds(terrainSupports));
    }
    public ExtractionLayout(List<Cell> cells, Map<BlockPosition, BlockExtraction.Block> fixedBlocks,
                            List<SurfaceAnchor> accessSurfaces, SurfaceAnchor entrance,
                            BlockPosition container, SurfaceAnchor storagePort,
                            Map<BlockPosition, Long> infrastructureIds,
                            Map<BlockPosition, BlockExtraction.Block> terrainSupports,
                            Map<BlockPosition, Long> terrainIds) {
        this(cells, fixedBlocks, accessSurfaces, entrance, Optional.of(new StorageSocket(container)), storagePort,
                infrastructureIds, terrainSupports, terrainIds);
    }
    public Set<SurfaceAnchor> cutSupports() {
        return cells.stream().map(Cell::source).map(SurfaceAnchor::new).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /** A proven approach needs a standing support after every planned cut. */
    public boolean preservesApproach(List<SurfaceAnchor> path) {
        return path.stream().map(SurfaceAnchor::support).map(cellsByPosition::get).filter(Objects::nonNull)
                .allMatch(cell -> cell.definition().before().equals(cell.definition().after()));
    }

    /** A surveyed face uses independently selected storage and declares no fabricated site infrastructure. */
    public static ExtractionLayout surveyed(List<Cell> cells, List<SurfaceAnchor> surfaces, SurfaceAnchor entrance,
            Map<BlockPosition, BlockExtraction.Block> knownTerrain) {
        return new ExtractionLayout(cells, Map.of(), surfaces, entrance, Optional.empty(), entrance,
                Map.of(), knownTerrain, initialInfrastructureIds(knownTerrain));
    }
    public ExtractionLayout(List<Cell> cells, Map<BlockPosition, BlockExtraction.Block> fixedBlocks,
            List<SurfaceAnchor> accessSurfaces, SurfaceAnchor entrance, Optional<StorageSocket> storageSocket,
            SurfaceAnchor storagePort, Map<BlockPosition, Long> infrastructureIds,
            Map<BlockPosition, BlockExtraction.Block> terrainSupports, Map<BlockPosition, Long> terrainIds) {
        cells = List.copyOf(cells); fixedBlocks = Map.copyOf(fixedBlocks);
        infrastructureIds = Map.copyOf(infrastructureIds);
        terrainSupports = terrainCopy(terrainSupports);
        terrainIds = terrainCopy(terrainIds);
        accessSurfaces = List.copyOf(accessSurfaces);
        Objects.requireNonNull(entrance); Objects.requireNonNull(storageSocket); Objects.requireNonNull(storagePort);
        if (!infrastructureIds.keySet().equals(fixedBlocks.keySet())
                || infrastructureIds.values().stream().distinct().count() != infrastructureIds.size()
                || infrastructureIds.values().stream().anyMatch(id -> id < 1))
            throw new IllegalArgumentException("infrastructure requires exact stable unique declaration identities");
        if (!terrainIds.keySet().equals(terrainSupports.keySet())
                || terrainIds.values().stream().distinct().count() != terrainIds.size()
                || terrainIds.values().stream().anyMatch(id -> id < 1))
            throw new IllegalArgumentException("natural terrain requires exact stable declaration identities");
        if (cells.isEmpty() || cells.size() > MAX_CELLS || fixedBlocks.size() > MAX_CELLS * 4
                || cells.stream().map(Cell::id).distinct().count() != cells.size()
                || cells.stream().map(Cell::source).distinct().count() != cells.size()
                || accessSurfaces.isEmpty() || accessSurfaces.size() > MAX_CELLS * 4
                || accessSurfaces.stream().distinct().count() != accessSurfaces.size()
                || terrainSupports.size() > MAX_CELLS * 4
                || terrainSupports.keySet().stream().anyMatch(fixedBlocks::containsKey)
                || terrainSupports.values().stream().anyMatch(block -> block.kind().equals("minecraft:air")))
            throw new IllegalArgumentException("extraction layout requires bounded unique source cells");
        Set<Long> ids = cells.stream().map(Cell::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
        var protectedBlocks = fixedBlocks;
        var naturalBlocks = terrainSupports;
        var sourcesByPosition = Collections.unmodifiableMap(cells.stream().collect(java.util.stream.Collectors.toMap(Cell::source, cell -> cell)));
        var sources = sourcesByPosition.keySet();
        var surfaces = Set.copyOf(accessSurfaces);
        if (cells.stream().anyMatch(cell -> !ids.containsAll(cell.prerequisites())
                    || protectedBlocks.containsKey(cell.source()))
                || storageSocket.filter(socket -> sources.contains(socket.position()) || !protectedBlocks.containsKey(socket.position())).isPresent()
                || !surfaces.contains(entrance) || !surfaces.contains(storagePort)
                || cells.stream().anyMatch(cell -> !surfaces.contains(cell.workstation()))
                || accessSurfaces.stream().anyMatch(surface -> !protectedBlocks.containsKey(surface.support())
                    && !naturalBlocks.containsKey(surface.support())
                    && !sources.contains(surface.support())
                    || sources.contains(surface.support())
                        && sourcesByPosition.get(surface.support()).definition().before().kind().equals("minecraft:air")
                    || protectedBlocks.containsKey(surface.support())
                        && protectedBlocks.get(surface.support()).kind().equals("minecraft:air")))
            throw new IllegalArgumentException("extraction source competes with protected access or storage geometry");
        for (var cell : cells) {
            BlockPosition feet = cell.workstation().support().offset(0, 1, 0);
            for (BlockPosition clearance : List.of(feet, feet.offset(0, 1, 0))) {
                var predecessor = sourcesByPosition.get(clearance);
                if (predecessor != null && (!cell.prerequisites().contains(predecessor.id())
                        || !predecessor.definition().after().kind().equals("minecraft:air")))
                    throw new IllegalArgumentException("extraction front can open before its standing clearance");
                var fixed = protectedBlocks.get(clearance);
                if (fixed != null && !fixed.kind().equals("minecraft:air"))
                    throw new IllegalArgumentException("extraction workstation has a fixed body obstruction");
            }
        }
        this.cells = cells; this.fixedBlocks = fixedBlocks; this.accessSurfaces = accessSurfaces;
        this.entrance = entrance; this.storageSocket = storageSocket; this.storagePort = storagePort;
        this.infrastructureIds = infrastructureIds;
        this.terrainSupports = terrainSupports;
        this.terrainIds = terrainIds;
        this.cellsById = cells.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Cell::id, cell -> cell));
        this.cellsByPosition = sourcesByPosition;
        var regions = new HashMap<Region, Set<BlockPosition>>();
        java.util.stream.Stream.of(fixedBlocks.keySet(), sourcesByPosition.keySet(), terrainSupports.keySet())
                .flatMap(Set::stream).forEach(position ->
                        regions.computeIfAbsent(Region.at(position), ignored -> new HashSet<>()).add(position));
        regions.replaceAll((region, positions) -> Collections.unmodifiableSet(positions));
        this.worksitePositions = Collections.unmodifiableMap(regions);
        this.horizontalExtent = io.farfrontier.palemirror.frontier.v3.model.geometry.HorizontalBlockExtent.enclosing(regions.values());
        var grouped = new LinkedHashMap<BlockExtraction.Definition, List<Long>>();
        for (var cell : cells) grouped.computeIfAbsent(cell.definition(), ignored -> new ArrayList<>()).add(cell.id());
        grouped.replaceAll((definition, idsForMaterial) -> List.copyOf(idsForMaterial));
        this.materialCells = Collections.unmodifiableMap(grouped);
        this.outputKinds = cells.stream().flatMap(cell -> cell.definition().coldOutput().stream())
                .map(BlockExtraction.Output::itemKind).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    public Cell require(long id) {
        var cell = cellsById.get(id);
        if (cell == null) throw new IllegalArgumentException("unknown extraction cell: " + id);
        return cell;
    }
    public List<Cell> cells() { return cells; }
    /** Declaration addresses only; current material/revision belongs to the deposit. */
    public Map<Region, Set<BlockPosition>> worksitePositions() { return worksitePositions; }
    public io.farfrontier.palemirror.frontier.v3.model.geometry.HorizontalBlockExtent horizontalExtent() { return horizontalExtent; }
    public Map<BlockPosition, Cell> cellsByPosition() { return cellsByPosition; }
    /** Read-only products of this exact immutable source declaration, compiled once. */
    public Set<String> outputKinds() { return outputKinds; }
    /** Declaration index only; the deposit owns current depletion and availability. */
    public Map<BlockExtraction.Definition, List<Long>> materialCells() { return materialCells; }
    public Map<BlockPosition, BlockExtraction.Block> fixedBlocks() { return fixedBlocks; }
    public List<SurfaceAnchor> accessSurfaces() { return accessSurfaces; }
    public SurfaceAnchor entrance() { return entrance; }
    public Optional<StorageSocket> storageSocket() { return storageSocket; }
    /** Historical authored bootstrap only. Runtime storage selection is independent. */
    public BlockPosition container() { return storageSocket.orElseThrow(() -> new IllegalStateException("site has no authored storage socket")).position(); }
    public SurfaceAnchor storagePort() { return storagePort; }
    public Map<BlockPosition, Long> infrastructureIds() { return infrastructureIds; }
    public Map<BlockPosition, BlockExtraction.Block> terrainSupports() { return terrainSupports; }
    public Map<BlockPosition, Long> terrainIds() { return terrainIds; }
    @Override public boolean equals(Object other) {
        return this == other || other instanceof ExtractionLayout layout && cells.equals(layout.cells)
                && fixedBlocks.equals(layout.fixedBlocks) && accessSurfaces.equals(layout.accessSurfaces)
                && entrance.equals(layout.entrance) && storageSocket.equals(layout.storageSocket)
                && storagePort.equals(layout.storagePort) && infrastructureIds.equals(layout.infrastructureIds)
                && terrainSupports.equals(layout.terrainSupports) && terrainIds.equals(layout.terrainIds);
    }
    @Override public int hashCode() {
        return Objects.hash(cells, fixedBlocks, accessSurfaces, entrance, storageSocket, storagePort, infrastructureIds, terrainSupports, terrainIds);
    }
    /** Append-only declaration admission: no old source, station, infrastructure or port may change. */
    public void requireExtensionOf(ExtractionLayout prior) {
        if (!entrance.equals(prior.entrance()) || !storageSocket.equals(prior.storageSocket()) || !storagePort.equals(prior.storagePort())
                || cells.size() <= prior.cells().size() || !cells.subList(0, prior.cells().size()).equals(prior.cells())
                || !accessSurfaces.containsAll(prior.accessSurfaces())
                || !retains(fixedBlocks, prior.fixedBlocks())
                || !retains(infrastructureIds, prior.infrastructureIds())
                || !retains(terrainSupports, prior.terrainSupports)
                || !retains(terrainIds, prior.terrainIds))
            throw new IllegalArgumentException("development changed an existing declaration");
    }
    /** MapN's entry-set membership iterates: containsAll makes large extensions quadratic. */
    private static <K, V> boolean retains(Map<K, V> current, Map<K, V> prior) {
        return prior.entrySet().stream().allMatch(entry -> entry.getValue().equals(current.get(entry.getKey())));
    }
    /** Preserve immutable, non-null declarations without MapN's clustered coordinate probes. */
    private static <V> Map<BlockPosition, V> terrainCopy(Map<BlockPosition, V> source) {
        var copy = new HashMap<BlockPosition, V>(source);
        copy.forEach((position, value) -> { Objects.requireNonNull(position); Objects.requireNonNull(value); });
        return Collections.unmodifiableMap(copy);
    }
}
