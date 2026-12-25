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
        exact(out, source.savedExactImage());
        out.writeBoolean(source.loading().isPresent());
        if (source.loading().isPresent()) {
            var load = source.loading().orElseThrow(); ResidentAuthorityCodec.operation(out, load.operation()); out.writeByte(load.predecessor().wireTag());
        }
        out.writeLong(source.leaseSequence()); out.writeBoolean(source.coldLease().isPresent());
        if (source.coldLease().isPresent()) lease(out, source.coldLease().orElseThrow());
    }
    static ResourceStockSource source(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); var id = new SubjectId(in.readUTF()); long generation = in.readLong();
        var phase = ResourceStockSource.Phase.require(in.readUnsignedByte());
        var image = new ArrayList<PhysicalStackBinding>(); int count = in.readUnsignedByte();
        if (count > 27) throw new IOException("source saved image exceeds native slots");
        for (int i = 0; i < count; i++) image.add(PhysicalStackBindingCodec.read(in));
        var exact = exact(in);
        var load = in.readBoolean() ? Optional.of(new ResourceStockSource.Load(ResidentAuthorityCodec.operation(in), ResourceStockSource.Phase.require(in.readUnsignedByte())))
                : Optional.<ResourceStockSource.Load>empty();
        return new ResourceStockSource(owner, id, generation, phase, image, exact, load, in.readLong(), in.readBoolean() ? Optional.of(lease(in)) : Optional.empty());
    }
    static void change(DataOutputStream out, ResourceStockSourceChange change) throws IOException {
        source(out, change.expected()); ResidentAuthorityCodec.operation(out, change.operation());
        switch (change) {
            case ResourceStockSourceChange.BeginLoad value -> { out.writeByte(1); exact(out, value.hotExactImage()); }
            case ResourceStockSourceChange.Loaded value -> {
                out.writeByte(2); out.writeByte(value.layouts().size());
                for (var layout : value.layouts()) ResourceStockCodec.layout(out, layout);
            }
            case ResourceStockSourceChange.Detached value -> {
                out.writeByte(3); out.writeByte(value.witnessed().size());
                for (var binding : value.witnessed()) PhysicalStackBindingCodec.write(out, binding);
                exact(out, value.exactWitness());
            }
            case ResourceStockSourceChange.Stored value -> {
                out.writeByte(7); out.writeByte(value.layouts().size());
                for (var layout : value.layouts()) ResourceStockCodec.layout(out, layout);
                exact(out, value.exactWitness());
            }
            case ResourceStockSourceChange.LoadCancelled ignored -> out.writeByte(8);
            case ResourceStockSourceChange.ColdHeld value -> { out.writeByte(5); claim(out, value.claim()); }
            case ResourceStockSourceChange.ColdReleased value -> { out.writeByte(6); lease(out, value.lease()); }
            case ResourceStockSourceChange.Conflict value -> {
                out.writeByte(4); out.writeByte(switch (value.problem()) { case MISSING_SOURCE -> 1; case FOREIGN_IMAGE -> 2; case PROJECTION_FAILED -> 3; });
            }
        }
    }
    static ResourceStockSourceChange change(DataInputStream in) throws IOException {
        var expected = source(in); var operation = ResidentAuthorityCodec.operation(in);
        return switch (in.readUnsignedByte()) {
            case 1 -> new ResourceStockSourceChange.BeginLoad(expected, operation, exact(in));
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
                yield new ResourceStockSourceChange.Detached(expected, operation, bindings, exact(in));
            }
            case 4 -> new ResourceStockSourceChange.Conflict(expected, operation, switch (in.readUnsignedByte()) {
                case 1 -> ResourceStockSourceChange.Problem.MISSING_SOURCE; case 2 -> ResourceStockSourceChange.Problem.FOREIGN_IMAGE;
                case 3 -> ResourceStockSourceChange.Problem.PROJECTION_FAILED; default -> throw new IOException("unknown source conflict");
            });
            case 5 -> new ResourceStockSourceChange.ColdHeld(expected, operation, claim(in));
            case 6 -> new ResourceStockSourceChange.ColdReleased(expected, operation, lease(in));
            case 7 -> {
                int count = in.readUnsignedByte(); if (count > 27) throw new IOException("stored source account bound");
                var layouts = new ArrayList<ResourceStockLayout>();
                for (int i = 0; i < count; i++) layouts.add(ResourceStockCodec.layout(in));
                yield new ResourceStockSourceChange.Stored(expected, operation, layouts, exact(in));
            }
            case 8 -> new ResourceStockSourceChange.LoadCancelled(expected, operation);
            default -> throw new IOException("unknown source handoff");
        };
    }
    static void claim(DataOutputStream out, ContainerColdLease.Claim claim) throws IOException {
        source(out, claim.source()); ResidentAuthorityCodec.operation(out, claim.operation()); out.writeUTF(claim.actor().value()); ExactItemStateCodec.write(out, claim.item());
        out.writeByte(claim.direction() == ActorContainerItemOrder.Direction.TAKE ? 1 : 2); out.writeByte(claim.slot());
        ResourceStockColdCodec.capacity(out, claim.capacity()); exact(out, claim.exact()); ShipmentStateCodec.endpoint(out, claim.endpoint());
    }
    static ContainerColdLease.Claim claim(DataInputStream in) throws IOException {
        var source = source(in); var operation = ResidentAuthorityCodec.operation(in); var actor = new SubjectId(in.readUTF()); var item = ExactItemStateCodec.read(in);
        var direction = switch (in.readUnsignedByte()) { case 1 -> ActorContainerItemOrder.Direction.TAKE; case 2 -> ActorContainerItemOrder.Direction.PLACE; default -> throw new IOException("invalid source use direction"); };
        return new ContainerColdLease.Claim(source, operation, actor, item, direction, in.readUnsignedByte(), ResourceStockColdCodec.capacity(in), exact(in), ShipmentStateCodec.endpoint(in));
    }
    static void lease(DataOutputStream out, ContainerColdLease lease) throws IOException { claim(out, lease.claim()); out.writeLong(lease.sequence()); }
    static ContainerColdLease lease(DataInputStream in) throws IOException { return new ContainerColdLease(claim(in), in.readLong()); }
    private static void exact(DataOutputStream out, ContainerExactImage image) throws IOException {
        ResidentAuthorityCodec.owner(out, image.source()); out.writeUTF(image.container().value()); out.writeByte(image.slots().size());
        for (var slot : image.slots().keySet().stream().sorted().toList()) {
            out.writeByte(slot); var value = image.slots().get(slot); ResidentAuthorityCodec.owner(out, value.owner()); ExactItemStateCodec.write(out, value.item());
        }
    }
    private static ContainerExactImage exact(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); var container = new SubjectId(in.readUTF());
        int count = in.readUnsignedByte(); if (count > 27) throw new IOException("source exact slot bound");
        var slots = new HashMap<Integer, ContainerExactImage.Entry>();
        for (int i = 0; i < count; i++) if (slots.putIfAbsent(in.readUnsignedByte(), new ContainerExactImage.Entry(ResidentAuthorityCodec.owner(in), ExactItemStateCodec.read(in))) != null)
            throw new IOException("duplicate exact source slot");
        return new ContainerExactImage(owner, container, slots);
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
