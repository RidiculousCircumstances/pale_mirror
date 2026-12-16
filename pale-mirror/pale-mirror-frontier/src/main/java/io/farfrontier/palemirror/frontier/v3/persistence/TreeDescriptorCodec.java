package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import java.io.*;
import java.util.*;

/** Exact immutable native tree declaration; no forestry jobs or depletion state. */
final class TreeDescriptorCodec {
    private TreeDescriptorCodec() { }
    static void write(DataOutputStream out, TreeDescriptor tree) throws IOException {
        out.writeLong(tree.id().value().getMostSignificantBits()); out.writeLong(tree.id().value().getLeastSignificantBits());
        out.writeLong(tree.generation()); out.writeUTF(tree.provider()); out.writeUTF(tree.species());
        FrontierValueCodec.writePosition(out, tree.origin()); out.writeInt(tree.logs().palette().size());
        for (var block : tree.logs().palette()) ExtractionSiteStateCodec.writeBlock(out, block);
        int[] logs = tree.logs().packed(); out.writeInt(logs.length); for (int log : logs) out.writeInt(log);
    }
    static TreeDescriptor read(DataInputStream in) throws IOException {
        var id = new TreeId(new UUID(in.readLong(), in.readLong())); long generation = in.readLong();
        String provider = in.readUTF(), species = in.readUTF(); var origin = FrontierValueCodec.readPosition(in);
        var palette = new ArrayList<BlockExtraction.Block>();
        for (int i = 0, n = count(in, 256); i < n; i++) palette.add(ExtractionSiteStateCodec.readBlock(in));
        int length = count(in, TreeBlocks.MAX_LOGS); var entries = new int[length];
        for (int i = 0; i < length; i++) entries[i] = in.readInt();
        return new TreeDescriptor(id, generation, provider, species, origin, new TreeBlocks(palette, entries));
    }
    private static int count(DataInputStream in, int maximum) throws IOException {
        int count = in.readInt(); if (count < 0 || count > maximum) throw new IllegalArgumentException("unbounded forest image");
        return count;
    }
}
