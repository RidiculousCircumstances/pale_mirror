package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import java.util.*;

/** Saved native predecessor of an admitted tree generation. Only forestry owns
 * the cuts; this footprint freezes COLD work before native exposure. Missing or
 * foreign blocks grant neither harvest credit nor permission to restore logs. */
public record ForestrySurface(TreeReference tree, long generation, Map<Integer, BlockExtraction.Block> saved,
        Set<ForestRegion> loading, boolean cold, boolean planted) {
    public ForestrySurface(TreeReference tree, long generation, Map<Integer, BlockExtraction.Block> saved, Set<ForestRegion> loading, boolean cold) {
        this(tree, generation, saved, loading, cold, false);
    }
    public static final BlockExtraction.Block AIR = new BlockExtraction.Block("minecraft:air", Map.of());
    public ForestrySurface {
        Objects.requireNonNull(tree); saved = Map.copyOf(saved); loading = Set.copyOf(loading);
        if (generation < 1 || saved.size() > TreeBlocks.MAX_LOGS || loading.size() > TreeBlocks.MAX_LOGS || cold && !loading.isEmpty())
            throw new IllegalArgumentException("tree surface lost its saved generation or load freeze");
    }
    public void require(ForestTree source) {
        var descriptor = source.declaration();
        if (!tree.equals(source.reference()) || !descriptor.footprint().containsAll(loading)
                || saved.entrySet().stream().anyMatch(entry -> entry.getKey() < 0 || entry.getKey() >= descriptor.logs().size()
                    || !entry.getValue().equals(descriptor.logs().block(entry.getKey())) && !entry.getValue().equals(AIR)
                        && !((planted || descriptor.generation() > 1) && entry.getValue().equals(descriptor.sapling()) && descriptor.roots().contains(entry.getKey()))))
            throw new IllegalArgumentException("tree surface belongs to a foreign generation or log footprint");
    }
    /** What this place should show: its log, its sapling once replanted, or nothing. */
    public Optional<BlockExtraction.Block> desired(ForestTree source, int log) { return desired(source, log, planted); }
    private static Optional<BlockExtraction.Block> desired(ForestTree source, int log, boolean planted) {
        if (planted && source.extracted(log) && source.declaration().roots().contains(log)) return Optional.of(source.declaration().sapling());
        return source.present(log) ? Optional.of(source.declaration().logs().block(log)) : source.extracted(log) ? Optional.of(AIR) : Optional.empty();
    }
    public boolean permitsCold(ForestTree source) {
        require(source);
        if (!cold || source.remaining() == 0) return false;
        for (int log = 0; log < source.declaration().logs().size(); log++) if (source.present(log)
                && !Objects.equals(saved.get(log), source.declaration().logs().block(log))
                && !(source.declaration().generation() > 1 && (AIR.equals(saved.get(log)) || source.declaration().sapling().equals(saved.get(log))))) return false;
        return true;
    }
    public ForestrySurface beginLoad(ForestTree source, ForestRegion column) {
        require(source);
        if (!source.declaration().footprint().contains(column)) throw new IllegalArgumentException("foreign tree source column");
        var next = new HashSet<>(loading); next.add(column);
        return new ForestrySurface(tree, generation, saved, next, false, planted);
    }
    public record Captured(ForestTree source, ForestrySurface surface) {
        public Captured { surface.require(source); }
    }
    /** Caller supplies every log from one flushed, still-unloaded image set.
     * Unknown or partial observations cannot withdraw or recreate a source. */
    public static Captured capture(ForestTree source, Optional<ForestrySurface> previous, Map<Integer, BlockExtraction.Block> observed, Set<Integer> foreignFabric) {
        previous.ifPresent(value -> { value.require(source); if (!value.loading().isEmpty()) throw new IllegalArgumentException("tree capture overtook a native load"); });
        if (observed.size() != source.declaration().logs().size() || observed.keySet().stream().anyMatch(log -> log < 0 || log >= source.declaration().logs().size())) throw new IllegalArgumentException("foreign saved tree observation");
        if (!observed.keySet().containsAll(foreignFabric)) throw new IllegalArgumentException("foreign fabric proof lies outside observed logs");
        var current = source; var image = new HashMap<Integer, BlockExtraction.Block>();
        boolean planted = previous.filter(ForestrySurface::planted).isPresent();
        for (int log = 0; log < source.declaration().logs().size(); log++) {
            if (foreignFabric.contains(log)) { if (current.present(log) || current.extracted(log)) current = current.external(log); continue; }
            var actual = observed.get(log); var wanted = desired(source, log, planted); if (wanted.isEmpty()) continue;
            var before = previous.map(ForestrySurface::saved).orElse(Map.of()).get(log);
            // An accepted virtual cut may not yet be present in the native save.
            // Keep that exact predecessor, never import it as an uncut new tree.
            if (before != null && !before.equals(wanted.orElseThrow()) && before.equals(actual)) { image.put(log, before); continue; }
            if (wanted.orElseThrow().equals(actual)) image.put(log, actual);
            else current = current.external(log);
        }
        return new Captured(current, new ForestrySurface(source.reference(), previous.map(value -> Math.incrementExact(value.generation())).orElse(1L), image, Set.of(), true, planted).rooted(current));
    }
    ForestrySurface planted(boolean next) { return next == planted ? this : new ForestrySurface(tree, generation, saved, loading, cold, next); }
    /** One lost sapling ends the planting. What is left of it belongs to the world. */
    private ForestrySurface rooted(ForestTree source) {
        if (!planted || source.felled()) return this;
        var image = new HashMap<>(saved); image.values().removeIf(source.declaration().sapling()::equals);
        return new ForestrySurface(tree, generation, image, loading, cold, false);
    }
    /** Saplings somebody can see now stand in the loaded world. */
    ForestrySurface rooted(ForestTree source, Set<Integer> roots) {
        require(source);
        if (cold || !planted || !loading.isEmpty() || roots.isEmpty() || !source.declaration().roots().containsAll(roots)) throw new IllegalArgumentException("sapling lacks its open planting site");
        var image = new HashMap<>(saved); roots.forEach(root -> image.put(root, source.declaration().sapling()));
        return new ForestrySurface(tree, generation, image, loading, false, true);
    }
    ForestrySurface uprooted(ForestTree after) { return new ForestrySurface(tree, generation, saved, loading, cold, true).rooted(after); }
    boolean rootsShown(ForestTree source) { return source.declaration().roots().stream().allMatch(root -> source.declaration().sapling().equals(saved.get(root))); }
    /** A tree that grew before somebody's eyes stands complete at once. */
    ForestrySurface grownInSight(ForestTree next) {
        if (cold || !loading.isEmpty()) throw new IllegalArgumentException("visible tree growth lacks its loaded site");
        var image = new HashMap<Integer, BlockExtraction.Block>();
        for (int log = 0; log < next.declaration().logs().size(); log++) image.put(log, next.declaration().logs().block(log));
        return new ForestrySurface(next.reference(), Math.incrementExact(generation), image, Set.of(), false);
    }
    /** Growth while nobody looks keeps the saved predecessor: the grown logs await their first presentation. */
    ForestrySurface grown(ForestTree next) {
        if (!cold || saved.size() != next.declaration().logs().size()) throw new IllegalArgumentException("tree growth lacks its saved site");
        return new ForestrySurface(next.reference(), Math.incrementExact(generation), saved, Set.of(), true);
    }
    /** Called only after this domain has accepted its exact extraction result.
     * Native effects advance the predecessor; virtual effects await projection. */
    public ForestrySurface cut(ForestTree after, int log, boolean nativeEffect) {
        require(after);
        if (!after.extracted(log) || !nativeEffect && !saved.containsKey(log) || nativeEffect && cold)
            throw new IllegalArgumentException("tree cut lacks its admitted source or native exposure");
        var image = new HashMap<>(saved); if (nativeEffect) image.put(log, AIR);
        return new ForestrySurface(tree, generation, image, loading, cold, planted);
    }
    public Captured loaded(ForestTree source, ForestRegion column, Map<Integer, BlockExtraction.Block> presented, Set<Integer> conflicts) {
        require(source);
        var expected = new HashSet<Integer>();
        for (int log : saved.keySet()) if (ForestRegion.containing(source.declaration().logs().position(source.declaration().origin(), log)).equals(column)) expected.add(log);
        if (!loading.contains(column) || !expected.containsAll(conflicts) || !Collections.disjoint(presented.keySet(), conflicts))
            throw new IllegalArgumentException("tree presentation lost its frozen footprint");
        expected.removeAll(conflicts);
        if (!presented.keySet().equals(expected) || presented.entrySet().stream().anyMatch(entry -> !desired(source, entry.getKey()).equals(Optional.of(entry.getValue()))))
            throw new IllegalArgumentException("tree presentation omitted or changed its accepted postimage");
        var current = source; var image = new HashMap<>(saved);
        for (int log : conflicts) { image.remove(log); if (current.present(log) || current.extracted(log)) current = current.external(log); }
        image.putAll(presented); var next = new HashSet<>(loading); next.remove(column);
        return new Captured(current, new ForestrySurface(tree, generation, image, next, false, planted).rooted(current));
    }
}
