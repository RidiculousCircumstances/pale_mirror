package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.io.*;
import java.util.*;

/** Exact bounded terrain asset and snapshot grammar. It never invokes a generator during hydration. */
public final class SurveyedTerrainCodec {
    private static final int MAGIC=0x53545231, VERSION=2;
    public static final int MAX_BYTES=128*1024*1024;
    public static byte[] encode(SurveyedTerrain terrain) {
        try {
            var bytes=new ByteArrayOutputStream(); write(new DataOutputStream(bytes),terrain);
            if(bytes.size()>MAX_BYTES)throw new IllegalArgumentException("terrain asset byte limit exceeded");
            return bytes.toByteArray();
        } catch(IOException impossible) { throw new IllegalStateException(impossible); }
    }
    public static SurveyedTerrain decode(byte[] bytes) {
        if(bytes.length>MAX_BYTES)throw new IllegalArgumentException("terrain asset byte limit exceeded");
        try {
            var input=new DataInputStream(new ByteArrayInputStream(bytes)); var value=read(input);
            if(input.available()!=0)throw new IllegalArgumentException("trailing surveyed terrain bytes"); return value;
        } catch(IOException malformed) { throw new IllegalArgumentException("malformed surveyed terrain asset",malformed); }
    }
    static void write(DataOutputStream out,SurveyedTerrain terrain) throws IOException {
        out.writeInt(MAGIC);out.writeByte(VERSION);out.writeShort(terrain.minY());out.writeShort(terrain.maxY());
        out.writeUTF(terrain.sha256());out.writeShort(terrain.palette().size());
        for(var cell:terrain.palette())NavigationGeometryCodec.writeCell(out,Optional.of(cell));
        out.writeShort(terrain.climates().size());
        for(var climate:terrain.climates()) {
            out.writeUTF(climate.biome());out.writeInt(climate.baseTemperatureMilli());out.writeInt(climate.downfallMilli());
            out.writeBoolean(climate.precipitation());out.writeBoolean(climate.frostAtSurface());
        }
        out.writeInt(terrain.tiles().size());
        for(var entry:terrain.tiles().entrySet().stream().sorted(Comparator.comparingInt((Map.Entry<Region,SurveyedTerrain.Tile> e)->e.getKey().x())
                .thenComparingInt(e->e.getKey().z())).toList()) {
            out.writeInt(entry.getKey().x());out.writeInt(entry.getKey().z());var tile=entry.getValue();out.writeShort(tile.minY());out.writeShort(tile.maxY());out.writeInt(tile.runCount());
            for(int value:tile.starts())out.writeInt(value);for(short value:tile.ends())out.writeShort(value);
            for(short value:tile.cells())out.writeShort(value);
            for(short value:tile.ground()) { out.writeBoolean(value!=SurveyedTerrain.NO_GROUND);if(value!=SurveyedTerrain.NO_GROUND)out.writeShort(value); }
            if(!terrain.climates().isEmpty())for(short value:tile.climate())out.writeShort(value);
        }
    }
    static SurveyedTerrain read(DataInputStream in) throws IOException {
        return read(in, SurveyedTerrain.MAX_TILES);
    }
    static SurveyedTerrain read(DataInputStream in, int maximumTiles) throws IOException {
        if(in.readInt()!=MAGIC || in.readUnsignedByte()!=VERSION)throw new IllegalArgumentException("unsupported surveyed terrain grammar");
        int minY=in.readShort(),maxY=in.readShort();String expected=in.readUTF();int count=in.readUnsignedShort();
        if(minY < -2048 || maxY > 2048 || minY>=maxY || count<1 || count>SurveyedTerrain.MAX_PALETTE || !expected.matches("[a-f0-9]{64}"))
            throw new IllegalArgumentException("invalid surveyed terrain header");
        var palette=new ArrayList<NavigationCell>(count);
        for(int i=0;i<count;i++)palette.add(NavigationGeometryCodec.readCell(in).orElseThrow(()->new IllegalArgumentException("missing surveyed terrain palette cell")));
        int climateCount=in.readUnsignedShort();
        if(climateCount>SurveyedTerrain.MAX_CLIMATES)throw new IllegalArgumentException("terrain climate palette limit exceeded");
        var climates=new ArrayList<io.farfrontier.palemirror.frontier.v3.worldgen.SurfaceClimate>();
        for(int i=0;i<climateCount;i++)climates.add(new io.farfrontier.palemirror.frontier.v3.worldgen.SurfaceClimate(
                in.readUTF(),in.readInt(),in.readInt(),in.readBoolean(),in.readBoolean()));
        int tileCount=in.readInt();
        if(tileCount<1 || tileCount>maximumTiles)throw new IllegalArgumentException("terrain tile limit exceeded");
        var tiles=new LinkedHashMap<Region,SurveyedTerrain.Tile>();long totalRuns=0;
        for(int t=0;t<tileCount;t++) {
            var region=new Region(in.readInt(),in.readInt());int tileMin=in.readShort(),tileMax=in.readShort();
            if(tileMin<minY || tileMax>maxY || tileMin>=tileMax)throw new IllegalArgumentException("invalid terrain tile vertical coverage");
            int runs=in.readInt();
            if(runs<256 || runs>256*(tileMax-tileMin) || (totalRuns+=runs)>SurveyedTerrain.MAX_RUNS)
                throw new IllegalArgumentException("surveyed terrain run limit exceeded");
            int[] starts=new int[257];short[] ends=new short[runs],cells=new short[runs],ground=new short[256];
            for(int i=0;i<starts.length;i++)starts[i]=in.readInt();for(int i=0;i<runs;i++)ends[i]=in.readShort();
            for(int i=0;i<runs;i++)cells[i]=in.readShort();
            for(int i=0;i<256;i++)ground[i]=in.readBoolean() ? in.readShort() : SurveyedTerrain.NO_GROUND;
            short[] climate=climates.isEmpty() ? new short[0] : new short[256];
            for(int i=0;i<climate.length;i++)climate[i]=in.readShort();
            if(tiles.put(region,new SurveyedTerrain.Tile(tileMin,tileMax,starts,ends,cells,ground,climate))!=null)throw new IllegalArgumentException("duplicate surveyed terrain tile");
        }
        var terrain=new SurveyedTerrain(minY,maxY,palette,climates,tiles);
        if(!expected.equals(terrain.sha256()))throw new IllegalArgumentException("surveyed terrain fingerprint mismatch");return terrain;
    }
    private SurveyedTerrainCodec() { }
}
