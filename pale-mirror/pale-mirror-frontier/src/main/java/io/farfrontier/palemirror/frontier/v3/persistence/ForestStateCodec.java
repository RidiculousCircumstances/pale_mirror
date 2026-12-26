package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import java.io.*;
import java.util.*;

/** Compact source history. Hydration never rediscovers a tree or regenerates its logs. */
final class ForestStateCodec {
    private ForestStateCodec() { }
    static void write(DataOutputStream out, ForestState forest) throws IOException {
        out.writeInt(forest.regions().size());
        for (var region : forest.regions().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            out.writeInt(region.getKey().x()); out.writeInt(region.getKey().z()); out.writeInt(region.getValue().size());
            for (var tree : region.getValue().values().stream().sorted(Comparator.comparing(value -> value.declaration().id())).toList()) {
                writeSource(out, tree);
            }
        }
        out.writeLong(forest.nextWorkOrdinal()); out.writeInt(forest.work().size());
        for (var job : forest.work().values().stream().sorted(Comparator.comparing(ForestryWork::id)).toList()) ForestryWorkCodec.write(out, job);
    }
    static ForestState read(DataInputStream in) throws IOException {
        var regions = new HashMap<ForestRegion, Map<TreeId, ForestTree>>();
        for (int r = 0, n = count(in, ForestState.MAX_REGIONS); r < n; r++) {
            var region = new ForestRegion(in.readInt(), in.readInt()); var trees = new HashMap<TreeId, ForestTree>();
            for (int t = 0, m = count(in, ForestState.MAX_TREES_PER_REGION); t < m; t++) {
                var tree = readSource(in);
                if (trees.putIfAbsent(tree.declaration().id(), tree) != null) throw new IllegalArgumentException("duplicate forest tree");
            }
            if (regions.putIfAbsent(region, trees) != null) throw new IllegalArgumentException("duplicate forest region");
        }
        long ordinal = in.readLong(); var work = new LinkedHashMap<io.farfrontier.palemirror.frontier.v3.api.SubjectId, ForestryWork>();
        for (int i = 0, n = count(in, 64); i < n; i++) { var job = ForestryWorkCodec.read(in);
            if (work.putIfAbsent(job.id(), job) != null) throw new IllegalArgumentException("duplicate forestry work"); }
        return new ForestState(regions, work, ordinal);
    }
    static void writeSource(DataOutputStream out, ForestTree tree) throws IOException {
        TreeDescriptorCodec.write(out, tree.declaration()); out.writeLong(tree.revision());
        long[] absent = tree.absent(); out.writeInt(absent.length); for (long bits : absent) out.writeLong(bits);
        for (long bits : tree.extracted()) out.writeLong(bits);
        out.writeInt(tree.extractionOperations().size());
        for (var operation : new TreeMap<>(tree.extractionOperations()).entrySet()) { out.writeInt(operation.getKey()); out.writeUTF(operation.getValue()); }
    }
    static void writeCleared(DataOutputStream out, ForestTree tree) throws IOException {
        out.writeInt(tree.cleared().size());
        for (var entry : tree.cleared().entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparingInt(io.farfrontier.palemirror.frontier.v3.model.BlockPosition::x)
                .thenComparingInt(io.farfrontier.palemirror.frontier.v3.model.BlockPosition::y).thenComparingInt(io.farfrontier.palemirror.frontier.v3.model.BlockPosition::z))).toList()) {
            FrontierValueCodec.writePosition(out, entry.getKey()); ExtractionSiteStateCodec.writeBlock(out, entry.getValue().before()); out.writeUTF(entry.getValue().operation());
        }
    }
    static ForestTree readCleared(DataInputStream in, ForestTree tree) throws IOException {
        var cleared = new HashMap<io.farfrontier.palemirror.frontier.v3.model.BlockPosition, ForestTree.Cleared>();
        for (int i = 0, n = count(in, ForestTree.MAX_CLEARED); i < n; i++)
            if (cleared.putIfAbsent(FrontierValueCodec.readPosition(in), new ForestTree.Cleared(ExtractionSiteStateCodec.readBlock(in), in.readUTF())) != null)
                throw new IllegalArgumentException("duplicate cleared foliage");
        return new ForestTree(tree.declaration(), tree.revision(), tree.absent(), tree.extracted(), tree.extractionOperations(), cleared);
    }
    static ForestTree readSource(DataInputStream in) throws IOException {
        var declaration = TreeDescriptorCodec.read(in); long revision = in.readLong();
        int length = count(in, Math.ceilDiv(TreeBlocks.MAX_LOGS, 64)); var absent = new long[length];
        for (int b = 0; b < length; b++) absent[b] = in.readLong();
        var extracted = new long[length]; for (int b = 0; b < length; b++) extracted[b] = in.readLong();
        var operations = new HashMap<Integer, String>();
        for (int b = 0, receipts = count(in, TreeBlocks.MAX_LOGS); b < receipts; b++)
            if (operations.putIfAbsent(in.readInt(), in.readUTF()) != null) throw new IllegalArgumentException("duplicate forest consequence");
        return new ForestTree(declaration, revision, absent, extracted, operations);
    }
    private static int count(DataInputStream in, int maximum) throws IOException {
        int count = in.readInt(); if (count < 0 || count > maximum) throw new IllegalArgumentException("unbounded forest image");
        return count;
    }
}
