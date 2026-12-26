package io.farfrontier.palemirror.frontier.v3.model.forestry;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import java.util.*;

/** Tree-owned membership proof for a common bounded extraction batch. No resource credit here. */
public record TreeFelling(TreeReference tree, long sourceRevision, BlockExtractionBatch batch) {
    public TreeFelling { Objects.requireNonNull(tree); Objects.requireNonNull(batch);
        if (sourceRevision < 1) throw new IllegalArgumentException("felling needs the exact source revision"); }
    /** Rank serviceable offers by productive uses before the next mandatory return for maintenance. */
    public static Comparator<ExactItemStack> toolPreference(FrontierRuleset rules) {
        return Comparator.<ExactItemStack>comparingInt(item ->
                        (item.condition().remaining() - rules.tools().require(item.itemKind()).maintenanceReserve())
                                / rules.forestry().tool().wear()).reversed()
                .thenComparing(Comparator.<ExactItemStack>comparingInt(item -> rules.tools().require(item.itemKind()).speedPermille()).reversed())
                .thenComparing(ExactItemStack::id);
    }
    public static int affordableLogs(ForestTree tree, ExactItemStack tool, FrontierRuleset rules) {
        var requirement = rules.forestry().tool();
        if (!rules.tools().serviceable(tool, requirement)) return 0;
        int wear = tool.condition().remaining() - rules.tools().require(tool.itemKind()).maintenanceReserve();
        return Math.min(tree.remaining(), Math.min(rules.forestry().cargoItems(), wear / requirement.wear()));
    }
    public static TreeFelling prepareKnown(ForestTree tree, ActorExecutionId execution, SurfaceAnchor station,
                                           String operation, ForestryRules rules) {
        return prepareKnown(tree, execution, station, operation, rules, tree.remaining());
    }
    public static TreeFelling prepareKnown(ForestTree tree, ActorExecutionId execution, SurfaceAnchor station,
                                           String operation, ForestryRules rules, int count) {
        if (count < 1 || count > Math.min(tree.remaining(), Math.min(BlockExtractionBatch.MAX_BLOCKS, rules.cargoItems())))
            throw new IllegalArgumentException("cut does not fit the available tree and extraction/cargo envelope");
        var descriptor = tree.declaration();
        var remaining = remainingFromTop(tree);
        var contact = contact(tree);
        var effects = new ArrayList<BlockExtraction>();
        for (int log : remaining.subList(0, count)) {
            var source = descriptor.logs().block(log);
            var definition = rules.requireHarvest(descriptor.species(), source.kind()).definition(source, rules.tool());
            effects.add(BlockExtraction.prepareKnown(operation + "/log-" + log, execution,
                    descriptor.logs().position(descriptor.origin(), log), definition, source));
        }
        var batch = new BlockExtractionBatch(operation, execution, station, contact, effects); batch.totalOutput();
        return new TreeFelling(tree.reference(), tree.revision(), batch);
    }
    /** Opens a footing beside a covered trunk. Foliage carries nothing and leaves every log standing. */
    public static TreeFelling prepareClearing(ForestTree tree, ActorExecutionId execution, SurfaceAnchor station,
            String operation, ForestryRules rules, Map<BlockPosition, BlockExtraction.Block> foliage) {
        var limits = rules.clearing().orElseThrow(() -> new IllegalArgumentException("these rules leave foliage alone"));
        if (foliage.isEmpty() || foliage.size() > limits.maximumBlocks() || !Collections.disjoint(foliage.keySet(), tree.cleared().keySet()))
            throw new IllegalArgumentException("clearing exceeds its declared obstacle");
        var effects = foliage.entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparingInt(BlockPosition::y).reversed()
                .thenComparingInt(BlockPosition::x).thenComparingInt(BlockPosition::z))).map(entry -> clear(operation, execution, entry.getKey(), entry.getValue(), rules)).toList();
        return new TreeFelling(tree.reference(), tree.revision(), new BlockExtractionBatch(operation, execution, station, effects.getLast().target(), effects));
    }
    private static BlockExtraction clear(String operation, ActorExecutionId execution, BlockPosition at, BlockExtraction.Block before, ForestryRules rules) {
        return BlockExtraction.prepareKnown(operation + "/leaf-" + at.x() + "." + at.y() + "." + at.z(), execution, at,
                rules.clearing().orElseThrow().definition(before, rules.tool()), before);
    }
    public boolean clearing() {
        return batch.effects().getFirst().definition().outputPolicy() == BlockExtraction.OutputPolicy.CLEARING;
    }
    private void requireClearing(ForestTree source, int applied, ForestryRules rules) {
        for (int i = 0; i < batch.effects().size(); i++) {
            var effect = batch.effects().get(i); var settled = source.cleared().get(effect.target());
            if (!effect.equals(clear(batch.operationId(), batch.execution(), effect.target(), effect.definition().before(), rules))
                    || i < applied && (settled == null || !settled.operation().equals(effect.operationId())) || i >= applied && settled != null)
                throw new IllegalArgumentException("clearing replaced its foliage or settled prefix");
        }
    }
    /** The rest of the same cut under a resumed worker. */
    public TreeFelling resumed(ForestTree source, ActorExecutionId execution, String operation, int applied, ForestryRules rules) {
        if (!clearing()) return prepareKnown(source, execution, batch.workStation(), operation, rules, batch.effects().size() - applied);
        var foliage = new HashMap<BlockPosition, BlockExtraction.Block>();
        for (var effect : batch.effects().subList(applied, batch.effects().size())) foliage.put(effect.target(), effect.definition().before());
        return prepareClearing(source, execution, batch.workStation(), operation, rules, foliage);
    }
    /** The log a woodcutter works at until the final cut. */
    public static BlockPosition contact(ForestTree tree) {
        var descriptor = tree.declaration();
        return descriptor.logs().position(descriptor.origin(), remainingFromTop(tree).getLast());
    }
    private static List<Integer> remainingFromTop(ForestTree tree) {
        var descriptor = tree.declaration();
        var remaining = new ArrayList<Integer>();
        for (int i = 0; i < descriptor.logs().size(); i++) if (tree.present(i)) remaining.add(i);
        // Keep the lowest contact until the final cut, including partial cuts.
        remaining.sort(Comparator.<Integer>comparingInt(i -> descriptor.logs().position(descriptor.origin(), i).y()).reversed()
                .thenComparingInt(Integer::intValue));
        return remaining;
    }
    public boolean matchesCurrent(ForestTree source, ForestryRules rules) {
        try { requireCurrent(source, rules); return true; }
        catch (IllegalArgumentException changed) { return false; }
    }
    public void requireCurrent(ForestTree source, ForestryRules rules) {
        if (clearing()) { requireProgress(source, 0, rules); return; }
        if (!tree.matches(source.declaration()) || source.revision() != sourceRevision
                || !equals(prepareKnown(source, batch.execution(), batch.workStation(), batch.operationId(), rules, batch.effects().size())))
            throw new IllegalArgumentException("felling replaced its exact current object membership or consequence");
    }
    /** A consequence suffix is valid only after this exact already-settled prefix.
     * External edits advance the source revision and invalidate that proof. */
    public boolean matchesProgress(ForestTree source, int applied, ForestryRules rules) {
        try { requireProgress(source, applied, rules); return true; }
        catch (IllegalArgumentException changed) { return false; }
    }
    public void requireProgress(ForestTree source, int applied, ForestryRules rules) {
        if (!tree.matches(source.declaration()) || applied < 0 || applied >= batch.effects().size()
                || source.revision() != Math.addExact(sourceRevision, applied))
            throw new IllegalArgumentException("felling source generation/revision no longer matches its settled prefix");
        if (clearing()) { requireClearing(source, applied, rules); return; }
        var descriptor = source.declaration();
        var remaining = remainingFromTop(source);
        if (remaining.size() < batch.effects().size() - applied
                || !batch.contact().equals(descriptor.logs().position(descriptor.origin(), remaining.getLast())))
            throw new IllegalArgumentException("felling lost its current source contact");
        var indices = new HashSet<Integer>();
        for (int i = 0; i < batch.effects().size(); i++) {
            var effect = batch.effects().get(i);
            int log = source.declaration().logs().indexOf(source.declaration().origin(), effect.target());
            if (log < 0 || !indices.add(log) || !effect.definition().before().equals(source.declaration().logs().block(log))
                    || i < applied && (source.present(log) || !source.extracted(log) || !source.extractionOperation(log).equals(Optional.of(effect.operationId())))
                    || i >= applied && log != remaining.get(i - applied))
                throw new IllegalArgumentException("felling consequence replaced a source or settled log");
            var definition = rules.requireHarvest(source.declaration().species(), effect.definition().before().kind()).definition(effect.definition().before(), rules.tool());
            if (!effect.equals(io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.prepareKnown(
                    batch.operationId() + "/log-" + log, batch.execution(), effect.target(), definition, effect.definition().before())))
                throw new IllegalArgumentException("felling consequence differs from its declared harvest rule");
        }
    }

}
