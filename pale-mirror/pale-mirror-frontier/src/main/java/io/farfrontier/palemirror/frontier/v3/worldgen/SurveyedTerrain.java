package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** Immutable complete surveyed chunk columns. Missing tiles/heights are UNKNOWN, never a plane. */
public final class SurveyedTerrain {
    // Twelve192-radius town patches alone require7500 distinct tiles. The world
    // description still admits a finite exact union, including its survey links.
    public static final int MAX_TILES = SimulationCapacity.MAX_SPATIAL_REGIONS, MAX_PALETTE = 4096, MAX_CLIMATES = 1024, MAX_RUNS = 25_165_824;
    public static final short NO_GROUND = Short.MIN_VALUE;
    public static final short UNKNOWN_CELL = -1;
    public static final int COLUMNS_PER_TILE = 256;
    private final int minY, maxY;
    private final List<NavigationCell> palette;
    private final List<Optional<NavigationCell>> knownPalette;
    private final List<SurfaceClimate> climates;
    private final Map<Region, Tile> tiles;
    private final it.unimi.dsi.fastutil.longs.Long2ObjectMap<Tile> tileIndex;
    private final String sha256;
    private final Set<NavigationBlockState> states;

    /** Exclusive run ends use absolute Y; each tile explicitly covers all256 columns. */
    public static final class Tile {
        private final int minY,maxY;
        private final int[] starts;
        private final short[] ends, cells, ground, climate;
        private final int hash;
        private final BitSet knownColumns = new BitSet(COLUMNS_PER_TILE);
        public Tile(int minY,int maxY,int[] starts, short[] ends, short[] cells, short[] ground) {
            this(minY,maxY,starts,ends,cells,ground,new short[0]);
        }
        public Tile(int minY,int maxY,int[] starts, short[] ends, short[] cells, short[] ground, short[] climate) {
            if(minY < -2048 || maxY > 2048 || minY>=maxY)throw new IllegalArgumentException("invalid surveyed tile vertical coverage");
            this.minY=minY;this.maxY=maxY;
            if(climate.length!=0 && climate.length!=256)throw new IllegalArgumentException("invalid terrain climate column count");
            this.climate=climate.clone();
            if (starts.length != COLUMNS_PER_TILE+1 || ground.length != COLUMNS_PER_TILE
                    || ends.length != cells.length || ends.length > 256*4096)
                throw new IllegalArgumentException("invalid surveyed terrain tile arrays");
            this.starts=starts.clone(); this.ends=ends.clone(); this.cells=cells.clone(); this.ground=ground.clone();
            if (starts[0]!=0 || starts[256]!=ends.length) throw new IllegalArgumentException("incomplete surveyed terrain tile");
            for (int c=0;c<256;c++) if(starts[c]<0 || starts[c]>=starts[c+1] || starts[c+1]>ends.length)
                throw new IllegalArgumentException("invalid surveyed column bounds");
            for (int c=0;c<COLUMNS_PER_TILE;c++) {
                boolean known=true;
                for(int i=this.starts[c];i<this.starts[c+1];i++) if(this.cells[i]==UNKNOWN_CELL) { known=false;break; }
                if(known)knownColumns.set(c);
            }
            hash=Objects.hash(minY,maxY,Arrays.hashCode(this.starts),Arrays.hashCode(this.ends),Arrays.hashCode(this.cells),Arrays.hashCode(this.ground),Arrays.hashCode(this.climate));
        }
        public int minY() { return minY; }
        public int maxY() { return maxY; }
        public int[] starts() { return starts.clone(); }
        public short[] ends() { return ends.clone(); }
        public short[] cells() { return cells.clone(); }
        public short[] ground() { return ground.clone(); }
        public short[] climate() { return climate.clone(); }
        public int runCount() { return ends.length; }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object value) {
            return this==value || value instanceof Tile t && minY==t.minY && maxY==t.maxY && Arrays.equals(starts,t.starts) && Arrays.equals(ends,t.ends)
                    && Arrays.equals(cells,t.cells) && Arrays.equals(ground,t.ground) && Arrays.equals(climate,t.climate);
        }
    }
    public SurveyedTerrain(int minY, int maxY, List<NavigationCell> palette, Map<Region,Tile> tiles) {
        this(minY,maxY,palette,List.of(),tiles);
    }
    public SurveyedTerrain(int minY, int maxY, List<NavigationCell> palette, List<SurfaceClimate> climates, Map<Region,Tile> tiles) {
        if(climates.size()>MAX_CLIMATES || new HashSet<>(climates).size()!=climates.size())
            throw new IllegalArgumentException("invalid bounded terrain climate palette");
        this.climates=List.copyOf(climates);
        if(minY < -2048 || maxY > 2048 || minY>=maxY || maxY-minY>4096
                || palette.isEmpty() || palette.size()>MAX_PALETTE || tiles.isEmpty() || tiles.size()>MAX_TILES)
            throw new IllegalArgumentException("invalid bounded terrain survey");
        this.minY=minY; this.maxY=maxY; this.palette=List.copyOf(palette);
        this.knownPalette=this.palette.stream().map(Optional::of).toList();
        // Adjacent region hashes form dense runs. Map.copyOf's open addressing
        // clusters those runs; a copied bucket map keeps exact immutable facts
        // without a long linear probe for every body-clearance cell lookup.
        this.tiles=Collections.unmodifiableMap(new HashMap<>(tiles));
        var index=new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Tile>(tiles.size());
        this.tiles.forEach((region,tile)->index.put(address(region.x(),region.z()),tile));
        this.tileIndex=it.unimi.dsi.fastutil.longs.Long2ObjectMaps.unmodifiable(index);
        if(new HashSet<>(palette).size()!=palette.size() || palette.stream().anyMatch(c->c.observedState().isEmpty()))
            throw new IllegalArgumentException("terrain palette requires unique complete observed block declarations");
        long runs=0;
        for(var tile:this.tiles.values()) {
            if(tile.minY<minY || tile.maxY>maxY)throw new IllegalArgumentException("survey tile outside dimension height");
            if((runs+=tile.runCount())>MAX_RUNS)throw new IllegalArgumentException("terrain survey run limit exceeded");
            if(climates.isEmpty() != (tile.climate.length==0))throw new IllegalArgumentException("terrain climate column declaration missing or foreign");
            for(int c=0;c<256;c++) {
                if(tile.climate.length!=0 && tile.climate[c]!=UNKNOWN_CELL
                        && (Short.toUnsignedInt(tile.climate[c])>=climates.size() || tile.ground[c]==NO_GROUND))
                    throw new IllegalArgumentException("climate needs exact known ground and palette identity");
                int previous=tile.minY, previousCell=-1;
                for(int i=tile.starts[c];i<tile.starts[c+1];i++) {
                    int cell=Short.toUnsignedInt(tile.cells[i]);
                    if(tile.ends[i]<=previous || tile.ends[i]>tile.maxY || cell!=Short.toUnsignedInt(UNKNOWN_CELL) && cell>=palette.size() || cell==previousCell)
                        throw new IllegalArgumentException("invalid or noncanonical surveyed terrain run");
                    previous=tile.ends[i]; previousCell=cell;
                }
                if(previous!=tile.maxY || tile.ground[c]!=NO_GROUND && (tile.ground[c]<tile.minY || tile.ground[c]>=tile.maxY))
                    throw new IllegalArgumentException("incomplete surveyed terrain column or foreign ground");
                if(tile.ground[c]!=NO_GROUND) {
                    var support=cell(tile,c,tile.ground[c]);
                    if(support==null || !support.dry() || support.shape().boxes().isEmpty())
                        throw new IllegalArgumentException("survey ground has no dry collision support");
                }
            }
        }
        states=palette.stream().map(c->c.observedState().orElseThrow()).collect(java.util.stream.Collectors.toUnmodifiableSet());
        sha256=digest();
    }
    /** Query-local assembly of exact native tiles. No overlap, implicit coverage or raised budget. */
    public static final class Builder {
        private final int minY,maxY;
        private final Map<NavigationCell,Short> cells=new LinkedHashMap<>();
        private final Map<SurfaceClimate,Short> climates=new LinkedHashMap<>();
        private final Map<Region,Tile> tiles=new LinkedHashMap<>();
        private long runs;
        public Builder(int minY,int maxY) { this.minY=minY;this.maxY=maxY; }
        public void add(SurveyedTerrain terrain) {
            if(terrain.minY!=minY || terrain.maxY!=maxY)throw new IllegalArgumentException("foreign terrain dimension height");
            if(tiles.size()+terrain.tiles.size()>MAX_TILES || terrain.tiles.keySet().stream().anyMatch(tiles::containsKey))
                throw new IllegalArgumentException("duplicate or excessive terrain tiles");
            long addedRuns=terrain.tiles.values().stream().mapToLong(Tile::runCount).sum();
            if(runs+addedRuns>MAX_RUNS)throw new IllegalArgumentException("terrain survey run limit exceeded");
            // Preflight every palette before changing the builder.
            if(java.util.stream.Stream.concat(cells.keySet().stream(),terrain.palette.stream()).distinct().count()>MAX_PALETTE
                    || java.util.stream.Stream.concat(climates.keySet().stream(),terrain.climates.stream()).distinct().count()>MAX_CLIMATES
                    || !climates.isEmpty() && terrain.climates.isEmpty()
                    || !tiles.isEmpty() && climates.isEmpty() && !terrain.climates.isEmpty())
                throw new IllegalArgumentException("incompatible or excessive terrain palettes");
            for(var cell:terrain.palette)cells.computeIfAbsent(cell,ignored->(short)cells.size());
            for(var climate:terrain.climates)climates.computeIfAbsent(climate,ignored->(short)climates.size());
            for(var entry:terrain.tiles.entrySet()) {
                var tile=entry.getValue();var mappedCells=tile.cells();var mappedClimate=tile.climate();
                for(int i=0;i<mappedCells.length;i++)if(mappedCells[i]!=UNKNOWN_CELL)
                    mappedCells[i]=cells.get(terrain.palette.get(Short.toUnsignedInt(mappedCells[i])));
                for(int i=0;i<mappedClimate.length;i++)if(mappedClimate[i]!=UNKNOWN_CELL)
                    mappedClimate[i]=climates.get(terrain.climates.get(Short.toUnsignedInt(mappedClimate[i])));
                tiles.put(entry.getKey(),new Tile(tile.minY,tile.maxY,tile.starts,tile.ends,mappedCells,tile.ground,mappedClimate));
            }
            runs+=addedRuns;
        }
        public SurveyedTerrain build() { return new SurveyedTerrain(minY,maxY,List.copyOf(cells.keySet()),List.copyOf(climates.keySet()),tiles); }
    }
    /** The same land after declared earthworks: exact new cells, and the new outdoor ground of each changed column.
     * Everything not named keeps its observed fact; unknown depth stays unknown. */
    public SurveyedTerrain worked(Map<BlockPosition,NavigationCell> works,Map<TerrainColumn,Integer> grounds) {
        if(works.isEmpty() && grounds.isEmpty())return this;
        var ids=new LinkedHashMap<NavigationCell,Short>();for(var cell:palette)ids.put(cell,(short)ids.size());
        var byTile=new HashMap<Region,Map<Integer,TreeMap<Integer,Short>>>();
        works.entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparingInt(BlockPosition::x)
                .thenComparingInt(BlockPosition::z).thenComparingInt(BlockPosition::y))).forEach(entry->{
            var p=entry.getKey();
            if(cellAt(p).isEmpty())throw new IllegalArgumentException("earthwork needs an observed cell at "+p);
            if(!ids.containsKey(entry.getValue())) {
                if(ids.size()==MAX_PALETTE)throw new IllegalArgumentException("terrain palette limit exceeded");
                ids.put(entry.getValue(),(short)ids.size());
            }
            byTile.computeIfAbsent(new Region(p.x()>>4,p.z()>>4),ignored->new HashMap<>())
                    .computeIfAbsent(column(p.x(),p.z()),ignored->new TreeMap<>()).put(p.y(),ids.get(entry.getValue()));
        });
        grounds.keySet().forEach(c->byTile.computeIfAbsent(new Region(c.x()>>4,c.z()>>4),ignored->new HashMap<>()));
        var next=new HashMap<>(tiles);
        for(var entry:byTile.entrySet()) {
            var tile=tiles.get(entry.getKey());if(tile==null)throw new IllegalArgumentException("earthwork outside the survey");
            var starts=new int[COLUMNS_PER_TILE+1];var ends=new it.unimi.dsi.fastutil.shorts.ShortArrayList();
            var cells=new it.unimi.dsi.fastutil.shorts.ShortArrayList();var ground=tile.ground();
            for(int c=0;c<COLUMNS_PER_TILE;c++) {
                starts[c]=ends.size();var changed=entry.getValue().getOrDefault(c,new TreeMap<>());int y=tile.minY;
                for(int i=tile.starts[c];i<tile.starts[c+1];i++) {
                    for(var work:changed.subMap(y,true,(int)tile.ends[i],false).entrySet()) {
                        if(work.getKey()>y)run(starts[c],ends,cells,work.getKey(),tile.cells[i]);
                        y=work.getKey()+1;run(starts[c],ends,cells,y,work.getValue());
                    }
                    if(y<tile.ends[i])run(starts[c],ends,cells,tile.ends[i],tile.cells[i]);
                    y=tile.ends[i];
                }
            }
            starts[COLUMNS_PER_TILE]=ends.size();
            grounds.forEach((c,y)->{if((c.x()>>4)==entry.getKey().x() && (c.z()>>4)==entry.getKey().z())ground[column(c.x(),c.z())]=y.shortValue();});
            next.put(entry.getKey(),new Tile(tile.minY,tile.maxY,starts,ends.toShortArray(),cells.toShortArray(),ground,tile.climate()));
        }
        return new SurveyedTerrain(minY,maxY,List.copyOf(ids.keySet()),climates,next);
    }
    private static void run(int start,it.unimi.dsi.fastutil.shorts.ShortArrayList ends,it.unimi.dsi.fastutil.shorts.ShortArrayList cells,int end,short cell) {
        if(ends.size()>start && cells.getShort(cells.size()-1)==cell)ends.set(ends.size()-1,(short)end);
        else {ends.add((short)end);cells.add(cell);}
    }
    /** Cells that differ from an earlier survey of the same tiles, as they are here. */
    public Map<BlockPosition,NavigationCell> worksSince(SurveyedTerrain before) {
        if(!tiles.keySet().equals(before.tiles.keySet()))throw new IllegalArgumentException("earthworks compare surveys of the same land");
        var result=new HashMap<BlockPosition,NavigationCell>();
        for(var region:tiles.keySet()) {
            var tile=tiles.get(region);if(tile==before.tiles.get(region))continue;
            for(int c=0;c<COLUMNS_PER_TILE;c++)for(int y=tile.minY;y<tile.maxY;y++) {
                var p=new BlockPosition(region.x()*16+c/16,y,region.z()*16+c%16);var now=cellAt(p);
                if(!now.equals(before.cellAt(p)))result.put(p,now.orElseThrow());
            }
        }
        return Map.copyOf(result);
    }
    public int minY() { return minY; }
    public int maxY() { return maxY; }
    public List<NavigationCell> palette() { return palette; }
    public List<SurfaceClimate> climates() { return climates; }
    public Map<Region,Tile> tiles() { return tiles; }
    public Set<NavigationBlockState> states() { return states; }
    public String sha256() { return sha256; }
    /** Positive full-height knowledge, including a column with no dry support. */
    public boolean supportColumnKnown(int x,int z) {
        var tile=tileIndex.get(address(x>>4,z>>4));
        return tile!=null && tile.minY==minY && tile.maxY==maxY && tile.knownColumns.get(column(x,z));
    }
    public OptionalInt groundAt(int x,int z) {
        var tile=tileIndex.get(address(x>>4,z>>4)); if(tile==null)return OptionalInt.empty();
        int ground=tile.ground[column(x,z)]; return ground==NO_GROUND ? OptionalInt.empty() : OptionalInt.of(ground);
    }
    public Optional<SurfaceClimate> climateAt(SurfaceAnchor surface) {
        var p=surface.support();var tile=tileIndex.get(address(p.x()>>4,p.z()>>4));
        if(tile==null || tile.climate.length==0)return Optional.empty();int c=column(p.x(),p.z());
        if(tile.ground[c]!=p.y() || tile.climate[c]==UNKNOWN_CELL)return Optional.empty();
        return Optional.of(climates.get(Short.toUnsignedInt(tile.climate[c])));
    }
    public Optional<NavigationCell> cellAt(BlockPosition position) {
        if(position.y()<minY || position.y()>=maxY)return Optional.empty();
        var tile=tileIndex.get(address(position.x()>>4,position.z()>>4));
        return tile==null || position.y()<tile.minY || position.y()>=tile.maxY ? Optional.empty()
                : knownCell(tile,column(position.x(),position.z()),position.y());
    }
    /** Candidate tops only; the common 3D body-clearance owner still proves standability. */
    public List<BlockPosition> supportCandidates(int x,int z) {
        var tile=tileIndex.get(address(x>>4,z>>4)); if(tile==null)return List.of();
        int c=column(x,z), start=tile.minY; var positions=new ArrayList<BlockPosition>();
        for(int i=tile.starts[c];i<tile.starts[c+1];i++) {
            int id=Short.toUnsignedInt(tile.cells[i]); int end=tile.ends[i];
            if(id==Short.toUnsignedInt(UNKNOWN_CELL)) { start=end;continue; }
            var fact=palette.get(id);
            if(fact.dry() && !fact.shape().boxes().isEmpty()) {
                if(fact.shape().equals(NavigationShape.FULL)) positions.add(new BlockPosition(x,end-1,z));
                else for(int y=start;y<end;y++)positions.add(new BlockPosition(x,y,z));
            }
            start=end;
        }
        return List.copyOf(positions);
    }
    private NavigationCell cell(Tile tile,int column,int y) {
        return knownCell(tile,column,y).orElse(null);
    }
    private Optional<NavigationCell> knownCell(Tile tile,int column,int y) {
        int low=tile.starts[column],high=tile.starts[column+1]-1;
        while(low<high) { int middle=(low+high)>>>1; if(tile.ends[middle]<=y)low=middle+1;else high=middle; }
        int id=Short.toUnsignedInt(tile.cells[low]);return id==Short.toUnsignedInt(UNKNOWN_CELL) ? Optional.empty() : knownPalette.get(id);
    }
    private static long address(int x,int z) { return ((long)x<<32) | (z & 0xffffffffL); }
    private static int column(int x,int z) { return (x&15)*16+(z&15); }
    private String digest() {
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            update(digest,"pm-surveyed-terrain-v2"); update(digest,minY+":"+maxY); update(digest,Integer.toString(palette.size()));
            for(var cell:palette) {
                var state=cell.observedState().orElseThrow();
                update(digest,state.kind()); update(digest,Integer.toString(state.properties().size()));
                new TreeMap<>(state.properties()).forEach((key,value)->{update(digest,key);update(digest,value);});
                update(digest,cell.shape().toString()); update(digest,Boolean.toString(cell.dry()));
                update(digest,cell.passageShape().toString());
            }
            update(digest,Integer.toString(climates.size()));
            for(var climate:climates) {
                update(digest,climate.biome());update(digest,Integer.toString(climate.baseTemperatureMilli()));
                update(digest,Integer.toString(climate.downfallMilli()));update(digest,Boolean.toString(climate.precipitation()));
                update(digest,Boolean.toString(climate.frostAtSurface()));
            }
            update(digest,Integer.toString(tiles.size()));
            tiles.entrySet().stream().sorted(Comparator.comparingInt((Map.Entry<Region,Tile> e)->e.getKey().x())
                    .thenComparingInt(e->e.getKey().z())).forEach(e->{
                update(digest,e.getKey().toString()); var tile=e.getValue();
                var buffer=ByteBuffer.allocate(8+4*tile.starts.length+2*(tile.ends.length+tile.cells.length+tile.ground.length+tile.climate.length));
                buffer.putInt(tile.minY).putInt(tile.maxY);for(var v:tile.starts)buffer.putInt(v);for(var v:tile.ends)buffer.putShort(v);
                for(var v:tile.cells)buffer.putShort(v);for(var v:tile.ground)buffer.putShort(v);for(var v:tile.climate)buffer.putShort(v);digest.update(buffer.array());
            });
            return HexFormat.of().formatHex(digest.digest());
        } catch(NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static void update(MessageDigest digest,String text) {
        byte[] bytes=text.getBytes(StandardCharsets.UTF_8);digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());digest.update(bytes);
    }
    @Override public boolean equals(Object value) { return this==value || value instanceof SurveyedTerrain t && sha256.equals(t.sha256); }
    @Override public int hashCode() { return sha256.hashCode(); }
}
