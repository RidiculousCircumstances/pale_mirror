package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CultivationSurface;
import java.io.*;
import java.util.*;

/** Current-schema field-source footprint, bounded by the admitted layout. */
final class CultivationSurfaceCodec {
    private CultivationSurfaceCodec() { }
    static void surfaces(DataOutputStream out, Map<SubjectId, CultivationSurface> surfaces) throws IOException {
        out.writeInt(surfaces.size());
        for (var entry : new TreeMap<>(surfaces).entrySet()) { CombatWire.id(out, entry.getKey()); write(out, entry.getValue()); }
    }
    static Map<SubjectId, CultivationSurface> surfaces(DataInputStream in) throws IOException {
        int count = UnitGroupStateCodec.count(in, ResourceSiteState.MAX_SITES); var result = new HashMap<SubjectId, CultivationSurface>();
        for (int i = 0; i < count; i++) if (result.putIfAbsent(CombatWire.id(in), read(in)) != null) throw new IOException("duplicate field source");
        return result;
    }
    static void write(DataOutputStream out, CultivationSurface value) throws IOException {
        out.writeLong(value.generation());out.writeLong(value.layoutRevision());image(out,value.saved());
        for(var cell:value.saved().keySet().stream().sorted(Comparator.comparingLong(ResourceFieldLayout.CellId::value)).toList())out.writeLong(value.savedGenerations().get(cell));
        columns(out,value.pending());
        out.writeInt(value.columns().size());
        for(var entry:value.columns().entrySet().stream().sorted(Comparator.comparingInt((Map.Entry<ResourceFieldLayout.ChunkColumn,CultivationSurface.Column>
            valueEntry)->valueEntry.getKey().x()).thenComparingInt(valueEntry->valueEntry.getKey().z())).toList()) {
            column(out,entry.getKey());out.writeLong(entry.getValue().generation());out.writeByte(entry.getValue().residence().wireTag());
        }
    }
    static CultivationSurface read(DataInputStream in) throws IOException {
        long generation=in.readLong(),layout=in.readLong();var image=image(in);var plants=new HashMap<ResourceFieldLayout.CellId,Long>();
        for(var cell:image.keySet().stream().sorted(Comparator.comparingLong(ResourceFieldLayout.CellId::value)).toList())plants.put(cell,in.readLong());
        var pending=columns(in);
        int size=UnitGroupStateCodec.count(in,ResourceFieldLayout.MAX_CELLS);var parts=new HashMap<ResourceFieldLayout.ChunkColumn,CultivationSurface.Column>();
        for(int i=0;i<size;i++)if(parts.putIfAbsent(column(in),new CultivationSurface.Column(in.readLong(),CultivationSurface.Residence.require(in.readUnsignedByte())))!=null)throw new IOException("duplicate field source partition");
        return new CultivationSurface(generation,layout,image,pending,parts,plants);
    }
    static void column(DataOutputStream out, ResourceFieldLayout.ChunkColumn value) throws IOException { out.writeInt(value.x()); out.writeInt(value.z()); }
    static ResourceFieldLayout.ChunkColumn column(DataInputStream in) throws IOException { return new ResourceFieldLayout.ChunkColumn(in.readInt(), in.readInt()); }
    private static void columns(DataOutputStream out, Set<ResourceFieldLayout.ChunkColumn> values) throws IOException {
        out.writeInt(values.size()); for (var column : values.stream().sorted(Comparator.comparingInt(ResourceFieldLayout.ChunkColumn::x).thenComparingInt(ResourceFieldLayout.ChunkColumn::z)).toList()) column(out, column);
    }
    private static Set<ResourceFieldLayout.ChunkColumn> columns(DataInputStream in) throws IOException {
        int count = UnitGroupStateCodec.count(in, ResourceFieldLayout.MAX_CELLS); var result = new HashSet<ResourceFieldLayout.ChunkColumn>();
        for (int i = 0; i < count; i++) if (!result.add(column(in))) throw new IOException("duplicate field source column"); return result;
    }
    static void image(DataOutputStream out, Map<ResourceFieldLayout.CellId, ResourceFieldPhysicalSurface.Condition> image) throws IOException {
        out.writeInt(image.size()); for (var entry : image.entrySet().stream().sorted(Comparator.comparingLong(entry -> entry.getKey().value())).toList()) {
            out.writeLong(entry.getKey().value()); var value = entry.getValue(); out.writeByte(ResourceFieldCycleStateCodec.soilTag(value.soil())); out.writeByte(ResourceFieldCycleStateCodec.cropTag(value.crop())); out.writeByte(value.growthStage());
        }
    }
    static Map<ResourceFieldLayout.CellId, ResourceFieldPhysicalSurface.Condition> image(DataInputStream in) throws IOException {
        int count = UnitGroupStateCodec.count(in, ResourceFieldLayout.MAX_CELLS); var result = new HashMap<ResourceFieldLayout.CellId, ResourceFieldPhysicalSurface.Condition>();
        for (int i = 0; i < count; i++) if (result.putIfAbsent(new ResourceFieldLayout.CellId(in.readLong()), new ResourceFieldPhysicalSurface.Condition(
                ResourceFieldCycleStateCodec.soil(in.readUnsignedByte()), ResourceFieldCycleStateCodec.crop(in.readUnsignedByte()), in.readUnsignedByte())) != null) throw new IOException("duplicate saved field image cell");
        return result;
    }
}
