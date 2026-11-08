package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.*;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.persistence.SurveyedTerrainCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;

/** Bounded authoring capture of an ALREADY LOADED chunk. No ticket, generation, paste or state mutation. */
final class FrontierV3TerrainCapture {
    private static final String CAPTURE_SESSION=UUID.randomUUID().toString();
    static String capture(ServerLevel level,String draft,int chunkX,int chunkZ) throws IOException {
        if(!draft.matches("[a-z0-9][a-z0-9_-]{0,63}"))throw new IllegalArgumentException("invalid terrain draft name");
        var chunk=level.getChunkSource().getChunkNow(chunkX,chunkZ);
        if(chunk==null)throw new IllegalArgumentException("terrain chunk is not loaded; visit it before capture");
        int min=level.getMinBuildHeight(),max=level.getMaxBuildHeight();
        if(min < -2048 || max > 2048 || max-min>4096)throw new IllegalArgumentException("terrain height exceeds capture bounds");
        var drafts=level.getServer().getServerDirectory().resolve("debug/pale-mirror/terrain-drafts");
        Files.createDirectories(drafts);var root=drafts.resolve(draft);
        if(!Files.exists(root))try(var files=Files.list(drafts)) {
            if(files.limit(16).count()>=16)throw new IllegalArgumentException("terrain draft limit reached; archive old drafts first");
        }
        Files.createDirectories(root);
        try(var files=Files.list(root)) {
            if(files.filter(p->p.getFileName().toString().endsWith(".terrain")).limit(SurveyedTerrain.MAX_TILES).count()>=SurveyedTerrain.MAX_TILES)
                throw new IllegalArgumentException("terrain tile draft limit reached");
        }
        Path output=root.resolve(chunkX+"_"+chunkZ+".terrain");
        if(Files.exists(output))throw new IllegalArgumentException("terrain tile draft already exists");
        var identity=new JsonObject();identity.addProperty("format","pm-loaded-terrain-capture-v1");
        identity.addProperty("captureSession",CAPTURE_SESSION);identity.addProperty("seed",level.getSeed());identity.addProperty("dimension",level.dimension().location().toString());
        Path header=root.resolve("source.json");
        if(Files.exists(header)) {
            if(!JsonParser.parseString(Files.readString(header)).equals(identity))throw new IllegalArgumentException("terrain draft belongs to a different world source");
        } else Files.writeString(header,identity.toString(),StandardOpenOption.CREATE_NEW);
        long started=System.nanoTime();
        var definitions=new IdentityHashMap<BlockState,Optional<NavigationCell>>();var palette=new ArrayList<NavigationCell>();
        var paletteIds=new LinkedHashMap<NavigationCell,Short>();var ends=new ArrayList<Short>();var cells=new ArrayList<Short>();
        int[] starts=new int[257];short[] ground=new short[256];Arrays.fill(ground,SurveyedTerrain.NO_GROUND);
        var cursor=new BlockPos.MutableBlockPos();int unknown=0;
        for(int x=0;x<16;x++)for(int z=0;z<16;z++) {
            int column=x*16+z;starts[column]=ends.size();short prior=SurveyedTerrain.UNKNOWN_CELL;boolean first=true;
            int worldX=chunkX*16+x,worldZ=chunkZ*16+z;
            int support=chunk.getHeight(Heightmap.Types.OCEAN_FLOOR,x,z);
            for(int y=min;y<max;y++) {
                var block=chunk.getBlockState(cursor.set(worldX,y,worldZ));
                var observed=definitions.computeIfAbsent(block,b->FrontierV3NavigationShapes.declared(b,new BlockPosition(0,64,0),max-min,min).cell());
                short id;
                if(observed.isEmpty()) { id=SurveyedTerrain.UNKNOWN_CELL;unknown++; }
                else {
                    var fact=observed.orElseThrow();
                    if(!paletteIds.containsKey(fact)) {
                        if(palette.size()==SurveyedTerrain.MAX_PALETTE)throw new IllegalArgumentException("terrain palette limit exceeded");
                        paletteIds.put(fact,(short)palette.size());palette.add(fact);
                    }
                    id=paletteIds.get(fact);
                    if(y==support && fact.dry() && !fact.shape().boxes().isEmpty())ground[column]=(short)y;
                }
                if(first) { prior=id;first=false; }
                else if(id!=prior) { ends.add((short)y);cells.add(prior);prior=id; }
            }
            ends.add((short)max);cells.add(prior);
        }
        starts[256]=ends.size();short[] endArray=new short[ends.size()],cellArray=new short[cells.size()];
        for(int i=0;i<ends.size();i++){endArray[i]=ends.get(i);cellArray[i]=cells.get(i);}
        var terrain=new SurveyedTerrain(min,max,palette,Map.of(new Region(chunkX,chunkZ),new SurveyedTerrain.Tile(starts,endArray,cellArray,ground)));
        byte[] encoded=SurveyedTerrainCodec.encode(terrain);
        if(!SurveyedTerrainCodec.decode(encoded).equals(terrain))throw new IllegalStateException("terrain capture failed exact self-read");
        Files.write(output,encoded,StandardOpenOption.CREATE_NEW);
        return "Captured loaded terrain "+chunkX+","+chunkZ+" cells="+(256L*(max-min))+" unknown="+unknown+" bytes="+encoded.length
                +" elapsedMillis="+(System.nanoTime()-started)/1_000_000+" sha256="+terrain.sha256();
    }
    private FrontierV3TerrainCapture() { }
}
