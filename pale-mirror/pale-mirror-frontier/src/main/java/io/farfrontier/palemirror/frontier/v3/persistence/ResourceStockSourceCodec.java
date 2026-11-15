package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Current source handoff grammar; its enclosing resource schema owns the version. */
final class ResourceStockSourceCodec {
    private ResourceStockSourceCodec() { }
    static void source(DataOutputStream out, ResourceStockSource source) throws IOException {
        ResidentAuthorityCodec.owner(out, source.owner()); out.writeUTF(source.container().value()); out.writeLong(source.generation());
        out.writeByte(source.phase().wireTag()); out.writeByte(source.savedImage().size());
        for (var binding : source.savedImage()) PhysicalStackBindingCodec.write(out, binding);
        out.writeBoolean(source.loading().isPresent());
        if (source.loading().isPresent()) {
            var load = source.loading().orElseThrow(); ResidentAuthorityCodec.operation(out, load.operation()); out.writeByte(load.predecessor().wireTag());
        }
    }
    static ResourceStockSource source(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); var id = new SubjectId(in.readUTF()); long generation = in.readLong();
        var phase = ResourceStockSource.Phase.require(in.readUnsignedByte());
        var image = new ArrayList<PhysicalStackBinding>(); int count = in.readUnsignedByte();
        if (count > 27) throw new IOException("source saved image exceeds native slots");
        for (int i = 0; i < count; i++) image.add(PhysicalStackBindingCodec.read(in));
        var load = in.readBoolean() ? Optional.of(new ResourceStockSource.Load(ResidentAuthorityCodec.operation(in), ResourceStockSource.Phase.require(in.readUnsignedByte())))
                : Optional.<ResourceStockSource.Load>empty();
        return new ResourceStockSource(owner, id, generation, phase, image, load);
    }
    static void change(DataOutputStream out, ResourceStockSourceChange change) throws IOException {
        source(out, change.expected()); ResidentAuthorityCodec.operation(out, change.operation());
        switch (change) {
            case ResourceStockSourceChange.BeginLoad ignored -> out.writeByte(1);
            case ResourceStockSourceChange.Loaded value -> {
                out.writeByte(2); out.writeByte(value.layouts().size());
                for (var layout : value.layouts()) ResourceStockCodec.layout(out, layout);
            }
            case ResourceStockSourceChange.Detached value -> {
                out.writeByte(3); out.writeByte(value.witnessed().size());
                for (var binding : value.witnessed()) PhysicalStackBindingCodec.write(out, binding);
            }
            case ResourceStockSourceChange.Conflict value -> {
                out.writeByte(4); out.writeByte(switch (value.problem()) { case MISSING_SOURCE -> 1; case FOREIGN_IMAGE -> 2; case PROJECTION_FAILED -> 3; });
            }
        }
    }
    static ResourceStockSourceChange change(DataInputStream in) throws IOException {
        var expected = source(in); var operation = ResidentAuthorityCodec.operation(in);
        return switch (in.readUnsignedByte()) {
            case 1 -> new ResourceStockSourceChange.BeginLoad(expected, operation);
            case 2 -> {
                int count = in.readUnsignedByte(); if (count > 27) throw new IOException("source load account bound");
                var layouts = new ArrayList<ResourceStockLayout>();
                for (int i = 0; i < count; i++) layouts.add(ResourceStockCodec.layout(in));
                yield new ResourceStockSourceChange.Loaded(expected, operation, layouts);
            }
            case 3 -> {
                int count = in.readUnsignedByte(); if (count > 27) throw new IOException("source detached slot bound");
                var bindings = new ArrayList<PhysicalStackBinding>();
                for (int i = 0; i < count; i++) bindings.add(PhysicalStackBindingCodec.read(in));
                yield new ResourceStockSourceChange.Detached(expected, operation, bindings);
            }
            case 4 -> new ResourceStockSourceChange.Conflict(expected, operation, switch (in.readUnsignedByte()) {
                case 1 -> ResourceStockSourceChange.Problem.MISSING_SOURCE; case 2 -> ResourceStockSourceChange.Problem.FOREIGN_IMAGE;
                case 3 -> ResourceStockSourceChange.Problem.PROJECTION_FAILED; default -> throw new IOException("unknown source conflict");
            });
            default -> throw new IOException("unknown source handoff");
        };
    }
    static void sources(DataOutputStream out, ResourceStockSources sources) throws IOException {
        out.writeInt(sources.containers().size());
        for (var id : sources.containers().keySet().stream().sorted().toList()) source(out, sources.containers().get(id));
        out.writeInt(sources.receipts().size());
        for (var id : sources.receipts().keySet().stream().sorted().toList()) change(out, sources.receipts().get(id));
    }
    static ResourceStockSources sources(DataInputStream in) throws IOException {
        var sources = new LinkedHashMap<SubjectId, ResourceStockSource>(); var receipts = new LinkedHashMap<SubjectId, ResourceStockSourceChange>();
        for (int i = 0, n = UnitGroupStateCodec.count(in, FungibleResourceLedger.MAX_ACCOUNTS); i < n; i++) {
            var source = source(in); if (sources.putIfAbsent(source.container(), source) != null) throw new IOException("duplicate source presentation");
        }
        for (int i = 0, n = UnitGroupStateCodec.count(in, FungibleResourceLedger.MAX_ACCOUNTS); i < n; i++) {
            var change = change(in); if (receipts.putIfAbsent(change.expected().container(), change) != null) throw new IOException("duplicate source handoff receipt");
        }
        return new ResourceStockSources(sources, receipts);
    }
}
