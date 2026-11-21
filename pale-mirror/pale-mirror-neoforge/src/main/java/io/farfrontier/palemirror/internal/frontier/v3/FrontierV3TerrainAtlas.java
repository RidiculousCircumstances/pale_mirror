package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import io.farfrontier.palemirror.PaleMirrorMod;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3EconomyProjection.row;

/** Generator-only observational tiles. Its single worker never retains or requests a native chunk. */
final class FrontierV3TerrainAtlas implements AutoCloseable {
    private static final Gson JSON = new Gson();
    private static final int SIDE = 16, HEIGHT_STRIDE = 4, MAX_FILES = 512;
    private static final Set<Integer> STEPS = Set.of(32,64,128,256,512,1024);
    record Tile(int step, int x, int z) {
        Tile {
            if (!STEPS.contains(step) || Math.abs((long)x * step * SIDE) > 29_900_000
                    || Math.abs((long)z * step * SIDE) > 29_900_000) throw new IllegalArgumentException("invalid atlas tile");
        }
        String file() { return step + "_" + x + "_" + z + ".json"; }
    }
    private final Path directory;
    private final UUID world;
    private final String dimension;
    private final long seed;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ScheduledExecutorService worker;
    private final LinkedHashSet<Tile> pending = new LinkedHashSet<>();
    private NoiseBasedChunkGenerator generator;
    private RandomState random;
    private FrontierV3NoiseColumnSampler columns;
    private String generation, lastRequest = "", failure;
    private long completed, hits, lastMillis, totalMillis, lastPublication;
    static FrontierV3TerrainAtlas start(UUID world, ServerLevel level) {
        try { return new FrontierV3TerrainAtlas(world, level); }
        catch (RuntimeException error) { PaleMirrorMod.LOGGER.warn("PMV3_ATLAS startup failed", error); return null; }
    }
    private FrontierV3TerrainAtlas(UUID world, ServerLevel level) {
        this.world = world; seed = level.getSeed(); dimension = level.dimension().location().toString();
        directory = level.getServer().getWorldPath(LevelResource.ROOT).resolve("terrain-atlas");
        var registry = level.registryAccess(); var ops = RegistryOps.create(JsonOps.INSTANCE, registry);
        var encoded = ChunkGenerator.CODEC.encodeStart(ops, level.getChunkSource().getGenerator()).getOrThrow();
        var height = LevelHeightAccessor.create(level.getMinBuildHeight(),level.getHeight());
        var server = level.getServer(); var resources = server.getResourceManager();
        worker = Executors.newSingleThreadScheduledExecutor(task -> {
            var thread = new Thread(task,"PM-TerrainAtlas"); thread.setDaemon(true); thread.setPriority(Thread.MIN_PRIORITY); return thread;
        });
        worker.execute(() -> {
            try {
                generator = (NoiseBasedChunkGenerator) ChunkGenerator.CODEC.parse(ops,encoded).getOrThrow();
                random = RandomState.create(generator.generatorSettings().value(),registry.lookupOrThrow(Registries.NOISE),seed);
                columns = new FrontierV3NoiseColumnSampler(generator,random,height,closed::get);
                generation = FrontierV3TerrainSearchCommands.generationFingerprint(server,resources,encoded,()-> {
                    if (closed.get()) throw new CancellationException();
                });
                prepareCache(directory, world, generation); publish("READY"); schedule(0);
            } catch (Exception error) { failed(error); }
        });
    }
    private void schedule(long delay) { if (!closed.get()) worker.schedule(this::advance,delay,TimeUnit.MILLISECONDS); }
    private void advance() {
        long began = System.nanoTime();
        try {
            Path request = directory.resolve("request.json");
            if (Files.isRegularFile(request) && Files.size(request) <= 16_384) {
                String text = Files.readString(request);
                if (!text.equals(lastRequest)) {
                    // Invalid or obsolete input cannot turn into a 100 ms retry
                    // loop. A new atomic request is a new opportunity to recover.
                    lastRequest = text;
                    var tiles = requestedTiles(text, world, generation);
                    for (var tile : tiles) {
                        if (Files.exists(directory.resolve(tile.file()))) hits++;
                        else if (pending.size() < 128) pending.add(tile);
                    }
                    failure = null;
                }
            }
            if (!pending.isEmpty()) {
                var tile = pending.iterator().next(); pending.remove(tile);
                if (!Files.exists(directory.resolve(tile.file()))) {
                    var data = sample(tile); write(directory.resolve(tile.file()),data); completed++; prune();
                }
                lastMillis = (System.nanoTime()-began)/1_000_000; totalMillis += lastMillis;
                failure = null; publish("READY");
            } else if (System.currentTimeMillis()-lastPublication > 10_000) publish(failure == null ? "READY" : "ERROR");
        } catch (Exception error) { failed(error); }
        // At most one worker and about half a core while busy. No Minecraft turn waits here.
        schedule(Math.max(100,Math.min(2000,(System.nanoTime()-began)/1_000_000)));
    }
    /** Derived tiles and a coalesced request belong to one exact generator image. */
    static void prepareCache(Path directory, UUID world, String generation) throws java.io.IOException {
        Files.createDirectories(directory);
        Path manifest = directory.resolve("manifest.json");
        if (Files.isRegularFile(manifest) && Files.size(manifest) <= 65_536) {
            try {
                var old = JsonParser.parseString(Files.readString(manifest)).getAsJsonObject();
                if (world.toString().equals(old.get("world").getAsString()) && generation.equals(old.get("generation").getAsString())) return;
            } catch (RuntimeException invalidMetadata) { /* Incomplete derived cache is regenerated. */ }
        }
        try (var files = Files.list(directory)) {
            for (Path file : files.filter(path -> path.getFileName().toString().matches("[0-9]+_-?[0-9]+_-?[0-9]+\\.json")
                    || path.getFileName().toString().equals("request.json")).toList())
                if (Files.isRegularFile(file)) Files.delete(file);
        }
    }
    /** Validate the whole bounded viewport before admitting any tile. Foreign
     * requests may race publication after restart and are simply obsolete. */
    static List<Tile> requestedTiles(String text, UUID world, String generation) {
        var value = JsonParser.parseString(text).getAsJsonObject();
        if (!world.toString().equals(value.get("world").getAsString()) || !generation.equals(value.get("generation").getAsString())) return List.of();
        var tiles = value.getAsJsonArray("tiles");
        if (tiles.size() > 36) throw new IllegalArgumentException("atlas viewport exceeds36tiles");
        var result = new ArrayList<Tile>();
        for (var element : tiles) {
            var key = element.getAsJsonObject();
            result.add(new Tile(key.get("step").getAsInt(), key.get("x").getAsInt(), key.get("z").getAsInt()));
        }
        return List.copyOf(result);
    }
    private Map<String,Object> sample(Tile tile) {
        int originX = tile.x()*tile.step()*SIDE, originZ = tile.z()*tile.step()*SIDE;
        int heightSide = SIDE/HEIGHT_STRIDE+1; var heights = new int[heightSide*heightSide];
        for (int z=0;z<heightSide;z++) for (int x=0;x<heightSide;x++)
            heights[z*heightSide+x] = columns.firstAir(originX+x*HEIGHT_STRIDE*tile.step(),originZ+z*HEIGHT_STRIDE*tile.step());
        var palette = new ArrayList<Map<String,Object>>(); var indices = new LinkedHashMap<String,Integer>(); var biomes = new int[SIDE*SIDE];
        for (int z=0;z<SIDE;z++) for (int x=0;x<SIDE;x++) {
            if (closed.get()) throw new CancellationException();
            int bx=originX+x*tile.step()+tile.step()/2, bz=originZ+z*tile.step()+tile.step()/2;
            int y=(int)Math.round(interpolate(heights,heightSide,(x+.5)/HEIGHT_STRIDE,(z+.5)/HEIGHT_STRIDE));
            var biome=generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(bx),QuartPos.fromBlock(Math.max(y,generator.getSeaLevel())),QuartPos.fromBlock(bz),random.sampler());
            String id=biome.unwrapKey().orElseThrow().location().toString();
            if (!indices.containsKey(id)) {
                indices.put(id,palette.size()); palette.add(row("id",id,"water",biome.is(BiomeTags.IS_OCEAN)||biome.is(BiomeTags.IS_RIVER)));
            }
            biomes[z*SIDE+x]=indices.get(id);
        }
        return row("schema",1,"world",world.toString(),"generation",generation,"dimension",dimension,"step",tile.step(),"x",tile.x(),"z",tile.z(),
                "side",SIDE,"heightStride",HEIGHT_STRIDE,"heights",heights,"palette",palette,"biomes",biomes,"seaLevel",generator.getSeaLevel(),
                "evidence","GENERATOR_FORECAST_BEFORE_FEATURES","surfaceBiome","AT_INTERPOLATED_BASE_HEIGHT");
    }
    static double interpolate(int[] values,int side,double x,double z) {
        int ix=Math.min(side-2,(int)Math.floor(x)), iz=Math.min(side-2,(int)Math.floor(z)); double dx=x-ix,dz=z-iz;
        return (values[iz*side+ix]*(1-dx)+values[iz*side+ix+1]*dx)*(1-dz)
                +(values[(iz+1)*side+ix]*(1-dx)+values[(iz+1)*side+ix+1]*dx)*dz;
    }
    private void prune() throws java.io.IOException {
        try (var stream=Files.list(directory)) {
            var files=stream.filter(p->p.getFileName().toString().matches("[0-9]+_-?[0-9]+_-?[0-9]+\\.json"))
                    .sorted(Comparator.comparingLong(p->{try{return Files.getLastModifiedTime(p).toMillis();}catch(java.io.IOException absent){return 0L;}})).toList();
            for(int index=0;index<files.size()-MAX_FILES;index++) Files.deleteIfExists(files.get(index));
        }
    }
    private void publish(String status) throws java.io.IOException {
        write(directory.resolve("manifest.json"),row("schema",1,"world",world.toString(),"dimension",dimension,"seed",Long.toString(seed),"generation",generation,
                "status",status,"error",failure,"updatedAt",System.currentTimeMillis(),"side",SIDE,"steps",STEPS.stream().sorted().toList(),
                "completed",completed,"cacheHits",hits,"pending",pending.size(),"heightProbes",columns==null?0:columns.columnsSampled(),
                "lastTileMillis",lastMillis,"totalTileMillis",totalMillis,"maxTiles",MAX_FILES)); lastPublication=System.currentTimeMillis();
    }
    private static void write(Path target,Object value) throws java.io.IOException {
        var temporary=target.resolveSibling(target.getFileName()+".tmp"); Files.writeString(temporary,JSON.toJson(value));
        Files.move(temporary,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    private void failed(Exception error) {
        if (closed.get()) return;
        failure=error.getClass().getSimpleName()+":"+error.getMessage(); PaleMirrorMod.LOGGER.warn("PMV3_ATLAS unavailable: {}",failure);
        try { Files.createDirectories(directory); publish("ERROR"); } catch (java.io.IOException ignored) { /* Original failure was logged. */ }
    }
    @Override public void close() {
        closed.set(true); worker.shutdownNow();
        try { worker.awaitTermination(3,TimeUnit.SECONDS); } catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
    }
}
