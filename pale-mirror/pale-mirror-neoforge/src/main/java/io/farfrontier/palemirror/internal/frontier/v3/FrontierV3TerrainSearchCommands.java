package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.*;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.serialization.JsonOps;
import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.worldgen.NaturalTerrainSearch;
import io.farfrontier.palemirror.frontier.v3.worldgen.NaturalLayoutForecast;
import io.farfrontier.palemirror.frontier.v3.worldgen.RainfedAgronomyRules;
import io.farfrontier.palemirror.frontier.v3.model.FrontierRuleset;
import io.farfrontier.palemirror.frontier.v3.model.FrontierRulesets;
import net.minecraft.commands.*;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.*;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;

/** Read-only, explicitly bounded generator search. Never loads chunks or writes simulation state. */
@EventBusSubscriber(modid = PaleMirrorMod.MOD_ID)
public final class FrontierV3TerrainSearchCommands {
    private static final TagKey<Biome> AGRICULTURE = TagKey.create(Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(PaleMirrorMod.MOD_ID, "agricultural_candidate"));
    private static final Map<MinecraftServer, Job> JOBS = new IdentityHashMap<>();
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MAX_REPORTS = 64;
    private static final long MAX_FINGERPRINT_BYTES = 512L * 1024 * 1024;
    private static final class Job {
        final UUID id = UUID.randomUUID(); Thread worker;
        volatile boolean cancelled, finished; volatile String status = "RUNNING";
        void cancel() { cancelled = true; if (worker != null) worker.interrupt(); }
    }
    private record ForecastRequest(FrontierRuleset rules,int index) { }
    public static LiteralArgumentBuilder<CommandSourceStack> branch() {
        return Commands.literal("terrain").requires(s -> s.hasPermission(4))
                .then(Commands.literal("columns").then(Commands.argument("x", IntegerArgumentType.integer(-29_000_000,29_000_000))
                        .then(Commands.argument("z", IntegerArgumentType.integer(-29_000_000,29_000_000))
                                .executes(c -> reply(c.getSource(), () -> compareColumns(c.getSource(),
                                        IntegerArgumentType.getInteger(c,"x"), IntegerArgumentType.getInteger(c,"z")))))))
                .then(Commands.literal("search").then(Commands.argument("seed", LongArgumentType.longArg())
                        .then(Commands.argument("x", IntegerArgumentType.integer(-29_000_000,29_000_000))
                                .then(Commands.argument("z", IntegerArgumentType.integer(-29_000_000,29_000_000))
                                        .executes(c -> reply(c.getSource(), () -> start(c.getSource(), LongArgumentType.getLong(c,"seed"),
                                                IntegerArgumentType.getInteger(c,"x"),IntegerArgumentType.getInteger(c,"z"))))))))
                .then(Commands.literal("forecast")
                        .then(Commands.argument("ruleset",com.mojang.brigadier.arguments.StringArgumentType.word())
                                .then(Commands.argument("settlement",IntegerArgumentType.integer(1,128))
                                        .executes(c->reply(c.getSource(),()->forecast(c.getSource(),
                                                com.mojang.brigadier.arguments.StringArgumentType.getString(c,"ruleset"),
                                                IntegerArgumentType.getInteger(c,"settlement")))))))
                .then(Commands.literal("source").executes(c->reply(c.getSource(),()->{
                    var level=c.getSource().getLevel();var spawn=level.getSharedSpawnPos();
                    return "seed="+level.getSeed()+" dimension="+level.dimension().location()+" spawnChunk="+(spawn.getX()>>4)+","+(spawn.getZ()>>4)
                            +" spawnChunkLoaded="+(level.getChunkSource().getChunkNow(spawn.getX()>>4,spawn.getZ()>>4)!=null);
                })))
                .then(Commands.literal("capture").then(Commands.argument("draft",com.mojang.brigadier.arguments.StringArgumentType.word())
                        .then(Commands.argument("chunkX",IntegerArgumentType.integer(-1_812_500,1_812_500))
                                .then(Commands.argument("chunkZ",IntegerArgumentType.integer(-1_812_500,1_812_500))
                                        .executes(c->reply(c.getSource(),()->{
                                            try { return FrontierV3TerrainCapture.capture(c.getSource().getLevel(),
                                                    com.mojang.brigadier.arguments.StringArgumentType.getString(c,"draft"),
                                                    IntegerArgumentType.getInteger(c,"chunkX"),IntegerArgumentType.getInteger(c,"chunkZ")); }
                                            catch(java.io.IOException failure) {throw new IllegalStateException("terrain capture IO failed",failure);}
                                        }))))))
                .then(Commands.literal("status").executes(c -> reply(c.getSource(), () -> status(c.getSource().getServer()))))
                .then(Commands.literal("cancel").executes(c -> reply(c.getSource(), () -> {
                    var job = JOBS.get(c.getSource().getServer()); if (job == null || job.finished) return "No active terrain search";
                    job.cancel(); return "Terrain search cancellation requested: " + job.id;
                })));
    }
    private static String start(CommandSourceStack source, long seed, int x, int z) {
        return start(source,seed,x,z,Optional.empty());
    }
    private static String forecast(CommandSourceStack source,String ruleset,int settlement) {
        var rules=FrontierRulesets.installed(ruleset);var policy=rules.genesis().natural().orElseThrow(
                ()->new IllegalArgumentException("forecast requires a natural world description"));
        int index=settlement-1;
        if(index>=rules.worldLayout().settlements().size())throw new IllegalArgumentException("absent settlement declaration");
        var center=rules.worldLayout().settlements().get(index);
        return start(source,policy.seed(),center.x(),center.z(),Optional.of(new ForecastRequest(rules,index)));
    }
    private static String start(CommandSourceStack source,long seed,int x,int z,Optional<ForecastRequest> forecast) {
        MinecraftServer server = source.getServer(); var previous = JOBS.get(server);
        if (previous != null && !previous.finished) throw new IllegalStateException("terrain search already active; use status/cancel");
        ServerLevel level = source.getLevel(); var generator = level.getChunkSource().getGenerator();
        if (!(generator instanceof NoiseBasedChunkGenerator)) throw new IllegalArgumentException("terrain search requires a noise generator; execute in minecraft:overworld");
        Path reports = reports(server);
        // Capture immutable generation inputs on the owner thread. Worker never queries live chunks.
        var registry = level.registryAccess(); var ops = RegistryOps.create(JsonOps.INSTANCE, registry);
        JsonElement generatorJson = ChunkGenerator.CODEC.encodeStart(ops,generator).getOrThrow();
        var height = LevelHeightAccessor.create(level.getMinBuildHeight(),level.getHeight());
        var resources = server.getResourceManager(); String dimension = level.dimension().location().toString();
        var policy = NaturalTerrainSearch.Policy.initialSlice(); var origin = new NaturalTerrainSearch.Point(x,z);
        var agronomy = RainfedAgronomyRules.natural(java.util.Map.of(io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, 1));
        var job = new Job(); JOBS.put(server,job);
        job.worker = new Thread(() -> {
            long started = System.nanoTime();
            try {
                job.status = "PREPARING_GENERATION_CONTEXT";
                // A fresh generator and RandomState per seed prevent seed-dependent caches crossing queries.
                var copy = (NoiseBasedChunkGenerator) ChunkGenerator.CODEC.parse(ops,generatorJson).getOrThrow();
                var random = RandomState.create(copy.generatorSettings().value(),registry.lookupOrThrow(Registries.NOISE),seed);
                String generationSha256=generationFingerprint(server,resources,generatorJson,()->check(job));
                var sampler = new FrontierV3NoiseColumnSampler(copy,random,height,
                        () -> job.cancelled || Thread.currentThread().isInterrupted());
                var terrain = new NaturalTerrainSearch.Source() {
                    public NaturalTerrainSearch.Biome biome(int bx, int bz) {
                        var biome = copy.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(bx),QuartPos.fromBlock(copy.getSeaLevel()+16),QuartPos.fromBlock(bz),random.sampler());
                        return new NaturalTerrainSearch.Biome(biome.unwrapKey().orElseThrow().location().toString(),
                                biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER),
                                biome.is(AGRICULTURE) && agronomy.suitable(FrontierV3TerrainCapture.climate(biome, new net.minecraft.core.BlockPos(bx, copy.getSeaLevel(), bz))));
                    }
                    public int firstAir(int bx, int bz) { return sampler.firstAir(bx,bz); }
                    public int seaLevel() { return copy.getSeaLevel(); }
                };
                if(forecast.isPresent()) {
                    var request=forecast.orElseThrow();var preparation=request.rules().genesis().natural().orElseThrow();
                    job.status="SAMPLING_LAYOUT_GRID";
                    var grid=NaturalLayoutForecast.sample(origin,preparation.settlementSurveyRadius(),16,terrain,
                            ()->job.cancelled || Thread.currentThread().isInterrupted());
                    check(job);job.status="ESTIMATING_LAYOUT";
                    var estimate=NaturalLayoutForecast.evaluate(seed,request.index(),request.rules(),grid,
                            ()->job.cancelled || Thread.currentThread().isInterrupted());
                    check(job);var report=new JsonObject();
                    report.addProperty("format","pm-natural-layout-forecast-v2");report.addProperty("searchId",job.id.toString());
                    report.addProperty("seed",seed);report.addProperty("dimension",dimension);
                    report.addProperty("generationSha256",generationSha256);report.add("generator",generatorJson);
                    report.addProperty("evidence",estimate.evidence());report.addProperty("placementAuthority",false);
                    report.addProperty("assumptions",estimate.assumptions());report.addProperty("outcome",estimate.outcome().name());
                    report.addProperty("rulesetSha256",estimate.rulesetSha256());report.addProperty("settlement",estimate.settlement());
                    report.addProperty("residents",estimate.residents());report.addProperty("requestedBuildings",estimate.requestedBuildings());
                    report.addProperty("nativeColumnSamples",sampler.columnsSampled());report.add("grid",JSON.toJsonTree(estimate.grid()));
                    report.add("buildings",JSON.toJsonTree(estimate.buildings()));
                    estimate.layout().ifPresent(layout->report.add("layout",JSON.toJsonTree(layout)));
                    estimate.reason().ifPresent(reason->report.addProperty("reason",reason));
                    report.addProperty("elapsedMillis",(System.nanoTime()-started)/1_000_000);
                    Path file=reports.resolve(job.id+".json");Files.writeString(file,JSON.toJson(report),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
                    job.status=estimate.outcome()+" buildings="+estimate.buildings().size()+" report="+file;
                    PaleMirrorMod.LOGGER.info("PMV3_TERRAIN_FORECAST id={} seed={} status={}",job.id,seed,job.status);
                    return;
                }
                job.status = "SAMPLING";
                var result = NaturalTerrainSearch.search(origin,policy,terrain,()->job.cancelled || Thread.currentThread().isInterrupted());
                // Repeated native queries check stable context ownership and prevent cached approximation drift.
                int parityChecks = 0;
                for(var offset:List.of(new NaturalTerrainSearch.Point(0,0),new NaturalTerrainSearch.Point(-1003,977),new NaturalTerrainSearch.Point(701,-701))) {
                    check(job);int bx=origin.x()+offset.x(),bz=origin.z()+offset.z();
                    if(sampler.firstAir(bx,bz)!=copy.getBaseHeight(bx,bz,Heightmap.Types.OCEAN_FLOOR_WG,height,random))
                        throw new IllegalStateException("generator column is not repeatable at native height at "+bx+","+bz);
                    parityChecks++;
                }
                for (var candidate : result.candidates()) {
                    for (var offset : List.of(new NaturalTerrainSearch.Point(0,0),new NaturalTerrainSearch.Point(17,-13),
                            new NaturalTerrainSearch.Point(-17,13))) {
                        check(job); int bx=candidate.center().x()+offset.x(), bz=candidate.center().z()+offset.z();
                        int nativeY=copy.getBaseHeight(bx,bz,Heightmap.Types.OCEAN_FLOOR_WG,height,random);
                        if (sampler.firstAir(bx,bz)!=nativeY) throw new IllegalStateException("generator column is not repeatable at native height at "+bx+","+bz);
                        parityChecks++;
                    }
                }
                check(job); var report = new JsonObject();
                report.addProperty("nativeColumnParityChecks",parityChecks); report.addProperty("nativeColumnSamples",sampler.columnsSampled());
                report.addProperty("samplingMethod","NATIVE_OCEAN_FLOOR_WG");
                report.addProperty("format","pm-natural-terrain-search-v1"); report.addProperty("searchId",job.id.toString());
                report.addProperty("generationSha256",generationSha256); report.addProperty("seed",seed);
                report.addProperty("dimension",dimension); report.addProperty("evidence","GENERATOR_SAMPLES_BEFORE_FEATURES");
                report.addProperty("placementAuthority",false); report.addProperty("elapsedMillis",(System.nanoTime()-started)/1_000_000);
                report.add("generator",generatorJson); report.add("origin",JSON.toJsonTree(origin)); report.add("policy",JSON.toJsonTree(policy)); report.add("result",JSON.toJsonTree(result));
                Path file = reports.resolve(job.id+".json");
                Files.writeString(file,JSON.toJson(report),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
                job.status = result.completion()+" candidates="+result.candidates().size()+" report="+file;
                PaleMirrorMod.LOGGER.info("PMV3_TERRAIN_SEARCH id={} seed={} status={}",job.id,seed,job.status);
            } catch (CancellationException cancelled) { job.status = "CANCELLED";
            } catch (Exception failure) {
                job.status = "FAILED: "+failure.getMessage(); PaleMirrorMod.LOGGER.error("PMV3_TERRAIN_SEARCH_FAILED id={}",job.id,failure);
            } finally { job.finished = true; }
        }, "PM-Natural-Terrain-Search");
        job.worker.setDaemon(true); job.worker.setPriority(Thread.NORM_PRIORITY); job.worker.start();
        return "Terrain search started: "+job.id+" seed="+seed+" dimension="+dimension+"; generator samples only";
    }
    private static Path reports(MinecraftServer server) {
        Path reports = server.getServerDirectory().resolve("debug/pale-mirror/terrain-search");
        try {
            Files.createDirectories(reports);
            try (var files = Files.list(reports)) { if (files.limit(MAX_REPORTS).count() >= MAX_REPORTS) throw new IllegalStateException("terrain search report limit reached; archive old reports first"); }
            return reports;
        } catch (java.io.IOException error) { throw new IllegalStateException("cannot prepare terrain reports", error); }
    }
    private static String compareColumns(CommandSourceStack source, int x, int z) {
        var server = source.getServer(); var previous = JOBS.get(server);
        if (previous != null && !previous.finished) throw new IllegalStateException("terrain search already active; use status/cancel");
        var reports = reports(server);
        var definition = FrontierV3GeneratorForecast.capture(source.getLevel());
        var dimension = source.getLevel().dimension().location().toString(); var seed = source.getLevel().getSeed();
        var job = new Job(); JOBS.put(server, job);
        job.worker = new Thread(() -> {
            try {
                job.status = "COMPARING_NATIVE_COLUMNS";
                var report = new JsonObject(); report.add("result", JSON.toJsonTree(FrontierV3GeneratorColumnsBenchmark.compare(
                        definition, x, z, () -> job.cancelled || Thread.currentThread().isInterrupted())));
                report.addProperty("dimension", dimension); report.addProperty("seed", seed);
                var file = reports.resolve(job.id + ".json");
                Files.writeString(file, JSON.toJson(report), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
                job.status = "COMPLETE report=" + file;
            } catch (CancellationException cancelled) { job.status = "CANCELLED";
            } catch (Exception failure) {
                job.status = "FAILED: " + failure.getMessage();
                PaleMirrorMod.LOGGER.error("PMV3_COLUMN_COMPARISON_FAILED id={}", job.id, failure);
            } finally { job.finished = true; }
        }, "PM-Natural-Terrain-Search");
        job.worker.setDaemon(true); job.worker.start();
        return "Native column comparison started: " + job.id + "; use terrain status";
    }
    static String generationFingerprint(ServerLevel level) {
        var ops=RegistryOps.create(JsonOps.INSTANCE,level.registryAccess());
        var generatorJson=ChunkGenerator.CODEC.encodeStart(ops,level.getChunkSource().getGenerator()).getOrThrow();
        try { return generationFingerprint(level.getServer(),level.getServer().getResourceManager(),generatorJson,()->{}); }
        catch(java.io.IOException | java.security.NoSuchAlgorithmException error) { throw new IllegalStateException("cannot bind natural generation provenance",error); }
    }
    static String generationFingerprint(MinecraftServer server, net.minecraft.server.packs.resources.ResourceManager resources,
            JsonElement generatorJson,Runnable check) throws java.io.IOException, java.security.NoSuchAlgorithmException {
                var digest = MessageDigest.getInstance("SHA-256"); long bytes = 0;
                update(digest,"pm-native-generation-inputs-v3"); update(digest,generatorJson.toString());
                update(digest,"native-structures="+server.getWorldData().worldGenOptions().generateStructures());
                // All effective resource stacks include merged biome tags and overridden generation data.
                var stacks = new TreeMap<ResourceLocation, List<net.minecraft.server.packs.resources.Resource>>();
                stacks.putAll(resources.listResourceStacks("worldgen", id -> id.getPath().endsWith(".json")));
                stacks.putAll(resources.listResourceStacks("tags/worldgen/biome", id -> id.getPath().endsWith(".json")));
                if (stacks.size() > 65_536) throw new IllegalStateException("generation resource fingerprint limit exceeded");
                for (var entry : new TreeMap<>(stacks).entrySet()) for (var resource : entry.getValue()) {
                    check.run(); update(digest,entry.getKey().toString()); update(digest,resource.sourcePackId());
                    try (var input = resource.open()) {
                        byte[] content = input.readNBytes(8 * 1024 * 1024 + 1);
                        if (content.length > 8 * 1024 * 1024 || (bytes += content.length) > MAX_FINGERPRINT_BYTES)
                            throw new IllegalStateException("generation resource bytes limit exceeded");
                        digest.update(content);
                    }
                }
                // Version strings alone do not bind runtime mixins: hash actual mod artifacts as well.
                int files = 0;
                for (var mod : ModList.get().getModFiles().stream().sorted(Comparator.comparing(m -> m.getFile().getFileName())).toList()) {
                    check.run(); var path = mod.getFile().getFilePath(); update(digest,mod.getFile().getFileName());
                    List<Path> paths;
                    if (Files.isDirectory(path)) try (var walk = Files.walk(path)) {
                        paths = walk.filter(Files::isRegularFile).limit(16_385).sorted().toList();
                    } else paths = List.of(path);
                    if ((files += paths.size()) > 16_384) throw new IllegalStateException("generation mod file limit exceeded");
                    for (var file : paths) {
                        check.run(); update(digest,Files.isDirectory(path) ? path.relativize(file).toString() : path.getFileName().toString());
                        try (var input = Files.newInputStream(file)) {
                            byte[] buffer = new byte[65_536]; int read;
                            while ((read = input.read(buffer)) >= 0) { check.run(); if ((bytes += read) > MAX_FINGERPRINT_BYTES) throw new IllegalStateException("generation fingerprint bytes limit exceeded"); digest.update(buffer,0,read); }
                        }
                    }
                }
                for (var directory : List.of(server.getServerDirectory().resolve("config"), server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("serverconfig"))) {
                    if (!Files.exists(directory)) continue;
                    var paths=FrontierV3GenerationConfigBytes.files(directory);
                    if ((files += paths.size()) > 16_384) throw new IllegalStateException("generation config file limit exceeded");
                    update(digest,directory.getFileName().toString());
                    for (var file : paths) {
                        check.run(); update(digest,directory.relativize(file).toString());
                        try (var input = Files.newInputStream(file)) {
                            byte[] content = input.readNBytes(8 * 1024 * 1024 + 1);
                            if (content.length > 8 * 1024 * 1024 || (bytes += content.length) > MAX_FINGERPRINT_BYTES)
                                throw new IllegalStateException("generation config bytes limit exceeded");
                            digest.update(FrontierV3GenerationConfigBytes.canonical(file,content));
                        }
                    }
                }
        return HexFormat.of().formatHex(digest.digest());
    }
    private static void check(Job job) { if (job.cancelled || Thread.currentThread().isInterrupted()) throw new CancellationException(); }
    private static void update(MessageDigest digest, String text) { byte[] bytes=text.getBytes(StandardCharsets.UTF_8); digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.length).array()); digest.update(bytes); }
    private static String status(MinecraftServer server) { var job=JOBS.get(server); return job==null ? "No terrain search" : job.id+" "+job.status; }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) { var job=JOBS.remove(event.getServer()); if(job!=null)job.cancel(); }
    private static int reply(CommandSourceStack source, java.util.function.Supplier<String> action) {
        try { String result=action.get(); source.sendSuccess(()->Component.literal(result),false); return 1; }
        catch(IllegalArgumentException | IllegalStateException failure) { source.sendFailure(Component.literal(failure.getMessage())); return 0; }
    }
    private FrontierV3TerrainSearchCommands() { }
}
