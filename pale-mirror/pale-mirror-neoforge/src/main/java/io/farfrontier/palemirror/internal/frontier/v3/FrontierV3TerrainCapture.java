package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.*;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurfaceClimate;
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
    private static final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> TERRAIN_GROUND=
            net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK,
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("pale_mirror","terrain_ground"));
    private static final String CAPTURE_SESSION=UUID.randomUUID().toString();
    static String capture(ServerLevel level,String draft,int chunkX,int chunkZ) throws IOException {
        if(!draft.matches("[a-z0-9][a-z0-9_-]{0,63}"))throw new IllegalArgumentException("invalid terrain draft name");
        var chunk=level.getChunkSource().getChunkNow(chunkX,chunkZ);
        if(chunk==null)throw new IllegalArgumentException("terrain chunk is not loaded; visit it before capture");
        if(level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BLOCK).getTag(TERRAIN_GROUND).filter(tag->tag.size()>0).isEmpty())
            throw new IllegalArgumentException("terrain capture requires its explicit terrain_ground tag");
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
        var captured=readLoaded(level,chunkX,chunkZ,max-min);var terrain=captured.terrain();
        byte[] encoded=SurveyedTerrainCodec.encode(terrain);
        if(!SurveyedTerrainCodec.decode(encoded).equals(terrain))throw new IllegalStateException("terrain capture failed exact self-read");
        Files.write(output,encoded,StandardOpenOption.CREATE_NEW);
        return "Captured loaded terrain "+chunkX+","+chunkZ+" cells="+captured.cells()+" unknown="+captured.unknownCells()+" bytes="+encoded.length
                +" elapsedMillis="+captured.elapsedMillis()+" sha256="+terrain.sha256();
    }
    record Captured(SurveyedTerrain terrain,int unknownCells,int cells,long elapsedMillis) { }
    /** Genesis may request bounded depth; below that explicit interval remains UNKNOWN. */
    static Captured readLoaded(ServerLevel level, int chunkX, int chunkZ, int depthBelowGround) {
        var survey = new LoadedSurvey(level, chunkX, chunkZ, depthBelowGround);
        return survey.advance(512).orElseThrow();
    }

    /** Native reads stay on their owning thread. Runtime scouting advances a
     * few columns at a time under the same ticket and write fence. */
    static final class LoadedSurvey {
        private final ServerLevel level;
        private final net.minecraft.world.level.chunk.LevelChunk chunk;
        private final int chunkX, chunkZ, min, max, depth;
        private final long started = System.nanoTime();
        private final Map<BlockState, Optional<NavigationCell>> definitions = new IdentityHashMap<>();
        private final List<NavigationCell> palette = new ArrayList<>();
        private final Map<NavigationCell, Short> paletteIds = new LinkedHashMap<>();
        private final List<Short> ends = new ArrayList<>(), cells = new ArrayList<>();
        private final int[] starts = new int[257], supports = new int[256];
        private final short[] ground = new short[256], climateByColumn = new short[256];
        private final List<SurfaceClimate> climates = new ArrayList<>();
        private final Map<SurfaceClimate, Short> climateIds = new LinkedHashMap<>();
        private final BlockPos.MutableBlockPos point = new BlockPos.MutableBlockPos();
        private int supportColumn, blockColumn, unknown, knownMin, lowest = Integer.MAX_VALUE;

        LoadedSurvey(ServerLevel level, int chunkX, int chunkZ, int depthBelowGround) {
            if (depthBelowGround < 1 || depthBelowGround > 4096) throw new IllegalArgumentException("invalid terrain survey depth");
            this.level = level;
            this.chunkX = chunkX; this.chunkZ = chunkZ; this.depth = depthBelowGround;
            chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
            if (chunk == null) throw new IllegalArgumentException("terrain capture cannot load a missing chunk");
            if (level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BLOCK)
                    .getTag(TERRAIN_GROUND).filter(tag -> tag.size() > 0).isEmpty())
                throw new IllegalArgumentException("terrain capture requires its explicit terrain_ground tag");
            min = level.getMinBuildHeight(); max = level.getMaxBuildHeight();
            Arrays.fill(ground, SurveyedTerrain.NO_GROUND);
            Arrays.fill(climateByColumn, SurveyedTerrain.UNKNOWN_CELL);
        }

        Optional<Captured> advance(int columns) {
            if (level.getChunkSource().getChunkNow(chunkX, chunkZ) != chunk) throw new IllegalStateException("survey column changed owner");
            while (supportColumn < 256 && columns > 0) {
                surveySupport(supportColumn++);
                columns--;
                if (supportColumn == 256) knownMin = lowest == Integer.MAX_VALUE ? min : Math.max(min, lowest - depth);
            }
            while (supportColumn == 256 && blockColumn < 256 && columns > 0) {
                surveyBlocks(blockColumn++);
                columns--;
            }
            if (blockColumn < 256) return Optional.empty();
            starts[256] = ends.size();
            var endArray = new short[ends.size()]; var cellArray = new short[cells.size()];
            for (int i = 0; i < ends.size(); i++) { endArray[i] = ends.get(i); cellArray[i] = cells.get(i); }
            var tile = new SurveyedTerrain.Tile(knownMin, max, starts, endArray, cellArray, ground,
                    climates.isEmpty() ? new short[0] : climateByColumn);
            var terrain = new SurveyedTerrain(min, max, palette, climates, Map.of(new Region(chunkX, chunkZ), tile));
            return Optional.of(new Captured(terrain, unknown, 256 * (max - knownMin), (System.nanoTime() - started) / 1_000_000));
        }

        private void surveySupport(int column) {
            int x = column / 16, z = column % 16;
            int support = Integer.MIN_VALUE;
            for (int y = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z); y >= min; y--) {
                if (chunk.getBlockState(point.set(chunkX * 16 + x, y, chunkZ * 16 + z)).is(TERRAIN_GROUND)) {
                    support = y;
                    break;
                }
            }
            supports[column] = support;
            if (support != Integer.MIN_VALUE) lowest = Math.min(lowest, support);
        }

        private void surveyBlocks(int column) {
            starts[column] = ends.size();
            short prior = SurveyedTerrain.UNKNOWN_CELL;
            int x = chunkX * 16 + column / 16, z = chunkZ * 16 + column % 16;
            for (int y = knownMin; y < max; y++) {
                var state = chunk.getBlockState(point.set(x, y, z));
                var observed = definitions.computeIfAbsent(state,
                        block -> FrontierV3NavigationShapes.declared(block, new BlockPosition(0, 64, 0), max - min, min).cell());
                short id = SurveyedTerrain.UNKNOWN_CELL;
                if (observed.isEmpty()) unknown++;
                else {
                    var fact = observed.orElseThrow();
                    id = paletteIds.computeIfAbsent(fact, key -> {
                        if (palette.size() == SurveyedTerrain.MAX_PALETTE) throw new IllegalArgumentException("terrain palette limit exceeded");
                        short next = (short) palette.size(); palette.add(key); return next;
                    });
                    if (y == supports[column] && fact.dry() && !fact.shape().boxes().isEmpty()) ground[column] = (short) y;
                }
                if (y > knownMin && id != prior) { ends.add((short) y); cells.add(prior); }
                prior = id;
            }
            ends.add((short) max); cells.add(prior);
            if (ground[column] == SurveyedTerrain.NO_GROUND) return;
            var surface = new BlockPos(x, ground[column] + 1, z);
            var climate = climate(level.getBiome(surface), surface);
            climateByColumn[column] = climateIds.computeIfAbsent(climate, key -> {
                if (climates.size() == SurveyedTerrain.MAX_CLIMATES) throw new IllegalArgumentException("terrain climate palette limit exceeded");
                short next = (short) climates.size(); climates.add(key); return next;
            });
        }
    }
    static SurfaceClimate climate(net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> holder, BlockPos surface) {
        var biome = holder.value();
        float temperature = biome.getBaseTemperature(), downfall = biome.getModifiedClimateSettings().downfall();
        if (!Float.isFinite(temperature) || !Float.isFinite(downfall)) throw new IllegalArgumentException("native biome has non-finite climate");
        return new SurfaceClimate(holder.unwrapKey().orElseThrow().location().toString(), Math.round(temperature * 1000),
                Math.round(downfall * 1000), biome.hasPrecipitation(), biome.coldEnoughToSnow(surface));
    }
    private FrontierV3TerrainCapture() { }
}
