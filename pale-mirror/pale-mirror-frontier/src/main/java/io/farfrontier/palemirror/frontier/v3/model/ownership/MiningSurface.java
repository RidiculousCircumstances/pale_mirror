package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import java.util.*;

/** Saved predecessor and load freeze of one finite surveyed cut, including
 * standing clearance. Only the extraction owner changes depletion. */
public record MiningSurface(SubjectId site, long generation, Map<BlockPosition, BlockExtraction.Block> saved,
        Set<BlockPosition> blocked, Set<ExtractionRegion> loading, boolean cold) {
    public static final int MAX_POSITIONS = ExtractionLayout.MAX_CELLS * 12;
    public MiningSurface {
        Objects.requireNonNull(site); saved = Map.copyOf(saved); blocked = Set.copyOf(blocked); loading = Set.copyOf(loading);
        if (generation < 1 || saved.size() > MAX_POSITIONS || blocked.size() > MAX_POSITIONS || loading.size() > MAX_POSITIONS || cold && !loading.isEmpty()
                || loading.stream().anyMatch(value -> !value.siteId().equals(site))) throw new IllegalArgumentException("mining surface lost its source generation or load freeze");
    }
    /** A durable removal is not yet a usable navigation fact until that exact
     * source image has been projected. No completed job is needed after recovery. */
    public static Set<BlockPosition> unprojectedSupports(Map<SubjectId, ExtractionOwnerState.Source> projected,
            Map<SubjectId, ExtractionOwnerState.Source> currentSources) {
        var result = new HashSet<BlockPosition>();
        for (var source : currentSources.values()) {
            var prior = projected.get(source.deposit().site().id());
            if (prior != null && prior.deposit().equals(source.deposit())) continue;
            for (var cell : source.deposit().site().layout().cells()) {
                var current = source.deposit().cells().get(cell.id());
                var before = prior == null ? null : prior.deposit().cells().get(cell.id());
                if (current.disposition() == ExtractionDeposit.Disposition.EXTRACTED
                        && !current.equals(before)) result.add(cell.source());
            }
        }
        return Set.copyOf(result);
    }
    public static Set<BlockPosition> footprint(ExtractionDeposit deposit) { return footprint(deposit.site().layout()); }
    public static Set<BlockPosition> footprint(ExtractionLayout layout) {
        var result = new HashSet<BlockPosition>(layout.fixedBlocks().keySet()); result.addAll(layout.terrainSupports().keySet()); layout.cells().forEach(cell -> result.add(cell.source()));
        for (var station : layout.accessSurfaces()) for (int height = 1; height <= 3; height++) result.add(station.support().offset(0, height, 0));
        return Set.copyOf(result);
    }
    public static Set<ExtractionRegion> regions(ExtractionDeposit deposit) {
        return footprint(deposit).stream().map(position -> new ExtractionRegion(deposit.site().id(), position.x() >> 4, position.z() >> 4)).collect(java.util.stream.Collectors.toSet());
    }
    public void require(ExtractionDeposit deposit) {
        var footprint = footprint(deposit);
        if (!site.equals(deposit.site().id()) || !footprint.containsAll(saved.keySet()) || !footprint.containsAll(blocked) || !regions(deposit).containsAll(loading))
            throw new IllegalArgumentException("mining surface has a foreign source footprint");
    }
    public Optional<BlockExtraction.Block> desired(ExtractionDeposit deposit, BlockPosition position) {
        var declared = ExtractionWorksiteBlocks.declaredAt(deposit, position);
        if (declared.isPresent()) {
            var block = declared.orElseThrow();
            if (block.key().role() == WorksiteBlock.Role.RESOURCE && deposit.cells().get(block.key().cell()).disposition() == ExtractionDeposit.Disposition.EXTERNALLY_CHANGED)
                return Optional.empty();
            return Optional.of(ExtractionWorksiteBlocks.current(deposit, block).block());
        }
        return Optional.ofNullable(saved.get(position));
    }
    public boolean permitsCold(ExtractionDeposit deposit) {
        require(deposit);
        if (!cold || !blocked.isEmpty()) return false;
        for (var cell : deposit.site().layout().cells()) if (deposit.cells().get(cell.id()).disposition() == ExtractionDeposit.Disposition.PRESENT
                && !Objects.equals(saved.get(cell.source()), cell.definition().before())) return false;
        return true;
    }
    public record Captured(ExtractionDeposit deposit, MiningSurface surface) { public Captured { surface.require(deposit); } }
    public static Captured capture(ExtractionDeposit deposit, Optional<MiningSurface> previous, Map<BlockPosition, BlockExtraction.Block> observed, Set<BlockPosition> foreign) {
        previous.ifPresent(value -> { value.require(deposit); if (!value.loading().isEmpty()) throw new IllegalArgumentException("mining capture overtook source exposure"); });
        if (!observed.keySet().equals(footprint(deposit)) || !observed.keySet().containsAll(foreign)) throw new IllegalArgumentException("incomplete mining predecessor");
        var current = deposit; var image = new HashMap<BlockPosition, BlockExtraction.Block>(); var blocked = new HashSet<BlockPosition>();
        for (var entry : observed.entrySet()) {
            var position = entry.getKey(); var actual = entry.getValue(); var declared = ExtractionWorksiteBlocks.declaredAt(deposit, position);
            if (declared.isEmpty()) {
                if (foreign.contains(position) || !actual.kind().equals("minecraft:air") && !actual.kind().equals("minecraft:cave_air")) blocked.add(position);
                else image.put(position, actual);
                continue;
            }
            var block = declared.orElseThrow();
            if (block.key().role() == WorksiteBlock.Role.RESOURCE && deposit.cells().get(block.key().cell()).disposition() == ExtractionDeposit.Disposition.EXTERNALLY_CHANGED) continue;
            var wanted = Optional.of(ExtractionWorksiteBlocks.current(deposit, block).block());
            var before = previous.map(MiningSurface::saved).orElse(Map.of()).get(position);
            boolean virtualCut = block.key().role() == WorksiteBlock.Role.RESOURCE
                    && deposit.cells().get(block.key().cell()).disposition() == ExtractionDeposit.Disposition.EXTRACTED && Objects.equals(before, actual);
            if (!foreign.contains(position) && (wanted.orElseThrow().equals(actual) || virtualCut)) { image.put(position, actual); continue; }
            current = external(current, block, actual); if (block.key().role() != WorksiteBlock.Role.RESOURCE) image.put(position, actual);
        }
        return new Captured(current, new MiningSurface(deposit.site().id(), previous.map(value -> Math.incrementExact(value.generation())).orElse(1L), image, blocked, Set.of(), true));
    }
    static ExtractionDeposit external(ExtractionDeposit deposit, WorksiteBlock declaration, BlockExtraction.Block actual) {
        var current = ExtractionWorksiteBlocks.current(deposit, declaration);
        return declaration.key().role() == WorksiteBlock.Role.RESOURCE ? deposit.observe(declaration.key().cell(), current.revision(), actual)
                : deposit.observeGeometry(declaration.position(), current.revision(), actual);
    }
    public MiningSurface beginLoad(ExtractionDeposit deposit, ExtractionRegion region) {
        require(deposit); if (!regions(deposit).contains(region)) throw new IllegalArgumentException("foreign mining source column");
        var next = new HashSet<>(loading); next.add(region); return new MiningSurface(site, generation, saved, blocked, next, false);
    }
    public MiningSurface extracted(ExtractionDeposit after, long cell, boolean nativeEffect) {
        require(after); var position = after.site().layout().require(cell).source();
        if (after.cells().get(cell).disposition() != ExtractionDeposit.Disposition.EXTRACTED || !nativeEffect && !saved.containsKey(position) || nativeEffect && cold)
            throw new IllegalArgumentException("mining cut lacks its admitted source or exposure");
        var image = new HashMap<>(saved); if (nativeEffect) image.put(position, after.cells().get(cell).knownBlock());
        return new MiningSurface(site, generation, image, blocked, loading, cold);
    }
    public Captured loaded(ExtractionDeposit deposit, ExtractionRegion region, Map<BlockPosition, BlockExtraction.Block> presented, Map<BlockPosition, BlockExtraction.Block> conflicts) {
        require(deposit); var expected = saved.keySet().stream().filter(region::contains).collect(java.util.stream.Collectors.toSet());
        if (!loading.contains(region) || !expected.containsAll(conflicts.keySet()) || !Collections.disjoint(presented.keySet(), conflicts.keySet())) throw new IllegalArgumentException("mining presentation lost its load footprint");
        expected.removeAll(conflicts.keySet());
        if (!presented.keySet().equals(expected) || presented.entrySet().stream().anyMatch(entry -> !desired(deposit, entry.getKey()).equals(Optional.of(entry.getValue()))))
            throw new IllegalArgumentException("mining presentation omitted its owned postimage");
        var current = deposit; var image = new HashMap<>(saved); var obstructed = new HashSet<>(blocked);
        for (var entry : conflicts.entrySet()) {
            image.remove(entry.getKey()); var declaration = ExtractionWorksiteBlocks.declaredAt(current, entry.getKey());
            if (declaration.isPresent()) current = external(current, declaration.orElseThrow(), entry.getValue()); else obstructed.add(entry.getKey());
        }
        image.putAll(presented); var next = new HashSet<>(loading); next.remove(region);
        return new Captured(current, new MiningSurface(site, generation, image, obstructed, next, false));
    }
}
