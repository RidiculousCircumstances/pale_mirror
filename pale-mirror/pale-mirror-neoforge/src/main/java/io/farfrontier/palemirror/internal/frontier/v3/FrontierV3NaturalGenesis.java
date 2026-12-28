package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierGenesisCodec;
import io.farfrontier.palemirror.frontier.v3.worldgen.*;
import io.farfrontier.palemirror.internal.world.GeologyRegistration;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.storage.LevelResource;
import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Pre-runtime natural genesis. Its durable preimages authorize initial fabric exactly once.
 * It neither advances the economy nor changes a recovered settlement. */
final class FrontierV3NaturalGenesis {
    private static final int FORMAT=4, WITHOUT_WORKS=3, MAX_BYTES=192*1024*1024, MAX_CELLS=1_000_000;
    private static final String PROVIDER="pale_mirror:natural_structures_v1";
    record Manifest(FrontierBootstrap bootstrap,io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState forest,
                    Map<BlockPosition,BlockExtraction.Block> before,Map<BlockPosition,BlockExtraction.Block> works) {
        Manifest(FrontierBootstrap bootstrap,io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState forest,
                Map<BlockPosition,BlockExtraction.Block> before) {this(bootstrap,forest,before,Map.of());}
        Manifest(FrontierBootstrap bootstrap,Map<BlockPosition,BlockExtraction.Block> before) {
            this(bootstrap,io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState.empty(),before);
        }
        FrontierV3WorldGenesis.Prepared prepared() {return new FrontierV3WorldGenesis.Prepared(bootstrap,forest);}
    }
    static FrontierV3WorldGenesis.Prepared prepare(ServerLevel level,FrontierRuleset rules) {
        if(rules.genesis().provider()!=WorldGenesisSpec.Provider.NATURAL_NOISE)
            throw new IllegalArgumentException("natural genesis requires its declared provider");
        FrontierV3GenesisChunkWindow.onServer(level,()-> {
            requireSterileGeneration(level.getServer().getWorldData().worldGenOptions().generateStructures());
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false,level.getServer());
            return null;
        });
        var policy=rules.genesis().natural().orElseThrow();
        if(policy.seed()!=level.getSeed() || !(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator))
            throw new IllegalArgumentException("natural genesis seed/generator mismatch");
        Path root=level.getServer().getWorldPath(LevelResource.ROOT).resolve("frontier-natural-genesis");
        Path manifestFile=root.resolve("manifest.bin"),applied=root.resolve("applied.sha256");
        try {
            if(Files.exists(applied)) {
                // Completed genesis is historical evidence, not permission to regenerate.
                // A compatible binary update is admitted by the joint checkpoint boundary;
                // its new whole-JAR hash must not relabel the original terrain survey.
                byte[] bytes=readBounded(manifestFile);var manifest=decode(bytes);
                var bootstrap=manifest.bootstrap();
                if(!bootstrap.ruleset().equals(rules))throw new IllegalStateException("natural genesis rules changed");
                var survey=bootstrap.terrain().surveyedTerrain().orElseThrow();
                survey.requireWorld(FrontierV3PhysicalWorld.WORLD_ID,level.getSeed());
                String originalContext="pm-natural-genesis-source-v1\n"+FrontierV3PhysicalWorld.WORLD_ID.value()+"\n"+level.getSeed()+"\n"
                        +rules.contentSha256()+"\n"+survey.generationSha256()+"\n";
                requirePreparationContext(root,originalContext,true);
                if(!Files.readString(applied).equals(sha256(bytes)))
                    throw new IllegalStateException("natural genesis receipt does not match manifest");
                return manifest.prepared(); // Never reapply initial fabric to an inhabited world.
            }
            String provenance=FrontierV3GenesisChunkWindow.onServer(level,()->FrontierV3TerrainSearchCommands.generationFingerprint(level));
            String context="pm-natural-genesis-source-v1\n"+FrontierV3PhysicalWorld.WORLD_ID.value()+"\n"+level.getSeed()+"\n"
                    +rules.contentSha256()+"\n"+provenance+"\n";
            var dimension=net.minecraft.world.level.dimension.DimensionType.getStorageFolder(
                    level.dimension(),level.getServer().getWorldPath(LevelResource.ROOT));
            boolean existing=hasNativeHistory(dimension);
            if(FrontierV3IndependentTerrainFixture.importRequested(rules) && !Files.exists(root.resolve("preparation-source.txt"))) {
                FrontierV3IndependentTerrainFixture.verifyImport(level,rules,root,dimension);
                existing=false; // Only the verified terrain image precedes this world's own genesis.
            }
            requirePreparationContext(root,context,existing);
            Manifest manifest;byte[] bytes;
            if(Files.exists(manifestFile)) {
                bytes=readBounded(manifestFile);manifest=decode(bytes);
                var bootstrap=manifest.bootstrap();
                if(!bootstrap.ruleset().equals(rules))throw new IllegalStateException("natural genesis rules changed");
                bootstrap.terrain().surveyedTerrain().orElseThrow().requireWorld(FrontierV3PhysicalWorld.WORLD_ID,level.getSeed());
                if(!bootstrap.terrain().surveyedTerrain().orElseThrow().generationSha256().equals(provenance))
                    throw new IllegalStateException("natural genesis generator/resources changed");
            } else {
                if(Files.exists(applied))throw new IllegalStateException("natural genesis manifest is missing");
                Path canonical=level.getServer().getWorldPath(LevelResource.ROOT).resolve("frontier-v3")
                        .resolve(FrontierV3PhysicalWorld.WORLD_ID.value().replace(':','_'));
                if(Files.exists(canonical))throw new IllegalStateException("canonical world lacks its natural genesis manifest");
                requireNoPlayers(level);
                var areas=NaturalPreparationAreas.compile(rules.worldLayout().bounds(),rules.worldLayout().settlements(),rules.genesis().hiveAnchors(),policy);
                long started=System.nanoTime();var generated=new HashSet<Region>();
                for(int index=0;index<rules.worldLayout().settlements().size();index++) {
                    var patch=NaturalPreparationAreas.settlementPatch(rules.worldLayout().bounds(),rules.worldLayout().settlements().get(index),policy);
                    generate(level,patch,generated,areas.size());
                    var local=capture(level,patch,policy,provenance);
                    writeSurvey(root,"preflight-"+(index+1),local);
                    var settlement=FrontierBootstrapper.settlement(level.getSeed(),index,rules,TerrainSurfacePlan.surveyed(local));
                    PaleMirrorMod.LOGGER.info("PMV3_NATURAL_GENESIS preflight={} buildings={} residents={} terrain={}",
                            settlement.id(),settlement.structures().size(),settlement.residents().size(),local.data().sha256());
                }
                generate(level,areas,generated,areas.size());
                // Neighbour generation can add features at patch borders. Final admission reads every patch again.
                var survey=capture(level,areas,policy,provenance);
                FrontierV3IndependentTerrainFixture.export(level,rules,provenance);
                // Bounded diagnostic evidence survives an unsuitable layout. Never read as genesis authority.
                writeSurvey(root,"survey",survey);
                PaleMirrorMod.LOGGER.info("PMV3_NATURAL_GENESIS surveyed chunks={} runs={} sha256={}",
                        areas.size(),survey.data().tiles().values().stream().mapToLong(SurveyedTerrain.Tile::runCount).sum(),survey.data().sha256());
                var bootstrap=FrontierBootstrapper.create(FrontierV3PhysicalWorld.WORLD_ID,level.getSeed(),rules,TerrainSurfacePlan.surveyed(survey));
                // Inter-settlement reachability belongs to each admitted journey, not world genesis.
                // Survey corridors provide knowledge; they promise neither roads nor shipments.
                var cells=FrontierGrayboxPlan.compileInitialSettlementFabric(bootstrap).cells();
                // The town stands on ground prepared for it. That ground is written first, where no building or street covers it.
                var works=new HashMap<BlockPosition,BlockExtraction.Block>();
                bootstrap.terrain().surveyedTerrain().orElseThrow().data().worksSince(survey.data()).forEach((p,cell)-> {
                    var state=cell.observedState().orElseThrow();
                    if(!cells.containsKey(p))works.put(p,new BlockExtraction.Block(state.kind(),state.properties()));
                });
                if(cells.size()+works.size()>MAX_CELLS)throw new IllegalStateException("natural initial fabric budget exceeded");
                var before=new LinkedHashMap<BlockPosition,BlockExtraction.Block>();
                var touched=new HashSet<>(cells.keySet());touched.addAll(works.keySet());var fabric=chunks(touched);
                FrontierV3GenesisChunkWindow.visit(level,List.copyOf(fabric.keySet()),"fabric-preimage",region->{
                    for(var p:fabric.get(region)) {
                        var pos=position(p);
                        if(!survey.tiles().containsKey(region))throw new IllegalStateException("fabric escapes surveyed geography at "+p);
                        var current=level.getBlockState(pos);
                        if(holdsContents(current))throw new IllegalStateException("initial fabric overlaps native block entity at "+p);
                        before.put(p,FrontierV3MinecraftBlockExtraction.describe(current));
                    }
                });
                var forest=FrontierV3NaturalForestGenesis.capture(level,bootstrap,touched);
                manifest=new Manifest(bootstrap,forest,Map.copyOf(before),Map.copyOf(works));bytes=encode(manifest);
                Files.createDirectories(root);writeAtomic(manifestFile,bytes);
                PaleMirrorMod.LOGGER.info("PMV3_NATURAL_GENESIS prepared chunks={} cells={} bytes={} elapsedMillis={} terrain={}",
                        areas.size(),cells.size(),bytes.length,(System.nanoTime()-started)/1_000_000,survey.data().sha256());
            }
            String digest=sha256(bytes);
            requireNoPlayers(level);
            apply(level,manifest);
            // Native chunks/attachments must be durable before the completion receipt.
            if(!FrontierV3GenesisChunkWindow.onServer(level,()->level.getServer().saveAllChunks(false,true,true)))throw new IllegalStateException("natural genesis native save failed");
            writeAtomic(applied,digest.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            PaleMirrorMod.LOGGER.info("PMV3_NATURAL_GENESIS applied manifest={}",digest);
            return manifest.prepared();
        } catch(IOException error) { throw new IllegalStateException("natural genesis persistence failed",error); }
    }
    private static void requireNoPlayers(ServerLevel level) {
        FrontierV3GenesisChunkWindow.onServer(level,()-> {
            if(!level.getServer().getPlayerList().getPlayers().isEmpty())throw new IllegalStateException("natural genesis must precede player admission");
            return null;
        });
    }
    /** Saved native options, not server.properties, govern both old and new chunks. */
    static void requireSterileGeneration(boolean generateStructures) {
        if(generateStructures)throw new IllegalStateException("sterile natural world requires saved generate-structures=false; select a fresh world");
    }
    private static void generate(ServerLevel level,List<Region> regions,Set<Region> generated,int total) {
        var pending=regions.stream().filter(region->!generated.contains(region)).toList();
        FrontierV3GenesisChunkWindow.generate(level,pending,region->{
            generated.add(region);
            if(generated.size()%64==0)PaleMirrorMod.LOGGER.info("PMV3_NATURAL_GENESIS generated={}/{}",generated.size(),total);
        });
    }
    private static WorldTerrainSurvey capture(ServerLevel level,List<Region> regions,WorldGenesisSpec.NaturalPreparation policy,String provenance) {
        var assembly=new SurveyedTerrain.Builder(level.getMinBuildHeight(),level.getMaxBuildHeight());
        FrontierV3GenesisChunkWindow.visit(level,regions,"survey",region->
                assembly.add(FrontierV3TerrainCapture.readLoaded(level,region.x(),region.z(),policy.depthBelowGround()).terrain()));
        return new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,FrontierV3PhysicalWorld.WORLD_ID,
                level.getSeed(),provenance,assembly.build());
    }
    private static void writeSurvey(Path root,String name,WorldTerrainSurvey survey)throws IOException {
        Files.createDirectories(root);
        writeAtomic(root.resolve(name+".terrain"),io.farfrontier.palemirror.frontier.v3.persistence.SurveyedTerrainCodec.encode(survey.data()));
        writeAtomic(root.resolve(name+"-source.txt"),(survey.canonicalText()+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    /** The Overworld can already have level.dat during a new custom dimension's Load event. */
    static boolean hasNativeHistory(Path dimension) throws IOException {
        for(String kind:List.of("region","entities","poi")) {
            Path directory=dimension.resolve(kind);
            if(Files.exists(directory))try(var files=Files.list(directory)) {
                if(files.anyMatch(Files::isRegularFile))return true;
            }
        }
        return false;
    }
    static void requirePreparationContext(Path root,String context,boolean existingWorld) throws IOException {
        Path source=root.resolve("preparation-source.txt");
        if(Files.exists(source)) {
            try(var input=Files.newInputStream(source)) {
                byte[] bytes=input.readNBytes(1025);
                if(bytes.length>1024 || !new String(bytes,java.nio.charset.StandardCharsets.UTF_8).equals(context))
                    throw new IllegalStateException("natural preparation belongs to a different world/rules/generator source");
            }
        } else {
            if(existingWorld)throw new IllegalStateException("existing physical dimension lacks owned natural preparation provenance; select a fresh world");
            Files.createDirectories(root);writeAtomic(source,context.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }
    private static void apply(ServerLevel level,Manifest manifest) {
        var bootstrap=manifest.bootstrap();var cells=FrontierGrayboxPlan.compileInitialSettlementFabric(bootstrap).cells();
        var works=manifest.works();var touched=new HashSet<>(cells.keySet());touched.addAll(works.keySet());
        if(!touched.equals(manifest.before().keySet()) || works.keySet().stream().anyMatch(cells::containsKey))throw new IllegalStateException("natural genesis preimage coverage changed");
        var byChunk=byChunk(cells);var regions=List.copyOf(byChunk.keySet());
        // Validate the complete intent before the first mutation; partial restart accepts only exact pre/postimages.
        FrontierV3GenesisChunkWindow.visit(level,regions,"fabric-preflight",region->{
            var entry=byChunk.get(region);
            for(var cell:entry.values()) {
                var p=cell.position();var pos=position(p);var current=level.getBlockState(pos);
                requirePreimage(pos,current,FrontierV3GrayboxPalette.block(cell.material()),manifest.before().get(p));
            }
            var chunk=level.getChunk(region.x(),region.z());
            if(chunk.hasData(GeologyRegistration.STRUCTURES)) {
                var actual=chunk.getData(GeologyRegistration.STRUCTURES);
                var expected=new FrontierV3GeneratedStructures(PROVIDER,bootstrap.ruleset().contentSha256(),bootstrap.seed(),entry);
                requireReceipt(actual,expected);
            }
        });
        var ground=chunks(works.keySet());
        FrontierV3GenesisChunkWindow.visit(level,List.copyOf(ground.keySet()),"ground-preflight",region->{
            for(var p:ground.get(region)) {
                var pos=position(p);requirePreimage(pos,level.getBlockState(pos),worked(works.get(p)),manifest.before().get(p));
            }
        });
        // Top down: no plant is left standing over moved soil, and no sand hangs before its bed is laid.
        FrontierV3GenesisChunkWindow.visit(level,List.copyOf(ground.keySet()),"ground-apply",region->{
            for(var p:ground.get(region).reversed())applyBlock(level,position(p),worked(works.get(p)));
        });
        // The manifest is one initial structure, not a succession of player placements.
        // Updating a native plant above a newly placed lower door can destroy that door
        // before its upper half is written. Keep declared shapes throughout the intent.
        FrontierV3GenesisChunkWindow.visit(level,regions,"fabric-apply",region->{
            for(var cell:byChunk.get(region).values()) applyFabricCell(level,cell);
        });
        FrontierV3GenesisChunkWindow.visit(level,List.copyOf(ground.keySet()),"ground-postimage",region->{
            for(var p:ground.get(region))if(!level.getBlockState(position(p)).equals(worked(works.get(p))))
                throw new IllegalStateException("prepared ground changed at "+p);
        });
        FrontierV3GenesisChunkWindow.visit(level,regions,"fabric-postimage",region->{
            requireFabricPostimages(level,byChunk.get(region).values());
            var chunk=level.getChunk(region.x(),region.z());
            chunk.setData(GeologyRegistration.STRUCTURES,Optional.of(new FrontierV3GeneratedStructures(
                    PROVIDER,bootstrap.ruleset().contentSha256(),bootstrap.seed(),byChunk.get(region))));
        });
    }
    private static NavigableMap<Region,Map<BlockPos,GrayboxCell>> byChunk(Map<BlockPosition,GrayboxCell> cells) {
        var result=new TreeMap<Region,Map<BlockPos,GrayboxCell>>(Comparator.comparingInt(Region::x).thenComparingInt(Region::z));
        for(var p:ordered(cells.keySet()))result.computeIfAbsent(new Region(p.x()>>4,p.z()>>4),ignored->new LinkedHashMap<>()).put(position(p),cells.get(p));
        return result;
    }
    private static NavigableMap<Region,List<BlockPosition>> chunks(Collection<BlockPosition> cells) {
        var result=new TreeMap<Region,List<BlockPosition>>(Comparator.comparingInt(Region::x).thenComparingInt(Region::z));
        for(var p:ordered(cells))result.computeIfAbsent(new Region(p.x()>>4,p.z()>>4),ignored->new ArrayList<>()).add(p);
        return result;
    }
    private static net.minecraft.world.level.block.state.BlockState worked(BlockExtraction.Block block) {
        return FrontierV3BlockStates.resolve(new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState(block.kind(),block.properties()));
    }
    static void applyFabricCell(ServerLevel level,GrayboxCell cell) {
        var pos=position(cell.position());
        applyBlock(level,pos,FrontierV3GrayboxPalette.block(cell.material()));
        FrontierV3AuthoredBlockData.apply(level,pos,cell.material());
    }
    private static void applyBlock(ServerLevel level,BlockPos pos,net.minecraft.world.level.block.state.BlockState expected) {
        var previous=level.getBlockState(pos);
        if(!previous.equals(expected)) {
            if(level.captureBlockSnapshots)throw new IllegalStateException("initial fabric cannot join another block capture");
            int snapshots=level.capturedBlockSnapshots.size();boolean changed;
            int flags=Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
            // Initial structure assembly must not run per-placement gameplay
            // (pumpkin golems, scheduled placement reactions, etc.). NeoForge's
            // capture preserves chunk lighting/heightmaps/block entities while
            // suppressing onPlace. Keep only our existing manifest as history.
            level.captureBlockSnapshots=true;
            try { changed=level.setBlock(pos,expected,flags); }
            finally {
                level.captureBlockSnapshots=false;
                level.capturedBlockSnapshots.subList(snapshots,level.capturedBlockSnapshots.size()).clear();
            }
            // Preserve normal state/POI/client bookkeeping without onPlace or
            // shape cascades. The native three-argument setter uses this limit.
            if(changed)level.markAndNotifyBlock(pos,level.getChunkAt(pos),previous,expected,flags,512);
        }
        if(!level.getBlockState(pos).equals(expected))throw new IllegalStateException("natural fabric write failed at "+pos);
    }
    /** No receipt is issued for an intent whose native postimages did not survive application. */
    static void requireFabricPostimages(ServerLevel level,Collection<GrayboxCell> cells) {
        for(var cell:cells) {
            var pos=position(cell.position());
            if(!level.getBlockState(pos).equals(FrontierV3GrayboxPalette.block(cell.material()))
                    || !FrontierV3GrayboxPalette.matches(level,pos,cell.material()))
                throw new IllegalStateException("natural fabric postimage changed at "+pos);
        }
    }
    /** Exact whole-intent preflight, also used for a resumed incomplete initial application. */
    /** Ground that keeps something of its own is never built over. A wild bee nest goes with its tree. */
    private static boolean holdsContents(net.minecraft.world.level.block.state.BlockState state) {
        return state.hasBlockEntity() && !state.is(net.minecraft.world.level.block.Blocks.BEE_NEST);
    }
    static void requirePreimage(BlockPos position,net.minecraft.world.level.block.state.BlockState current,
            net.minecraft.world.level.block.state.BlockState expected,BlockExtraction.Block before) {
        if(!current.equals(expected) && (holdsContents(current) || !FrontierV3MinecraftBlockExtraction.describe(current).equals(before)))
            throw new IllegalStateException("unclassified drift during natural genesis at "+position);
    }
    static void requireReceipt(Optional<FrontierV3GeneratedStructures> actual,FrontierV3GeneratedStructures expected) {
        // NeoForge can retain an optional attachment's empty default after a read.
        // It carries no receipt; a present foreign receipt remains a hard conflict.
        if(actual.isPresent() && !actual.orElseThrow().equals(expected))throw new IllegalStateException("foreign natural genesis chunk receipt");
    }
    static byte[] encode(Manifest manifest) throws IOException {
        var buffer=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(buffer)) {
            out.writeInt(FORMAT);var state=FrontierGenesisCodec.encode(new FrontierGenesisCodec.Image(manifest.bootstrap(),manifest.forest()));
            out.writeInt(state.length);out.write(state);writeBlocks(out,manifest.before());writeBlocks(out,manifest.works());
        }
        var payload=buffer.toByteArray();if(payload.length+32>MAX_BYTES)throw new IllegalArgumentException("natural genesis manifest budget exceeded");
        buffer.writeBytes(HexFormat.of().parseHex(sha256(payload)));return buffer.toByteArray();
    }
    private static void writeBlocks(DataOutputStream out,Map<BlockPosition,BlockExtraction.Block> blocks) throws IOException {
        out.writeInt(blocks.size());
        for(var p:ordered(blocks.keySet())) {
            out.writeInt(p.x());out.writeInt(p.y());out.writeInt(p.z());var block=blocks.get(p);
            out.writeUTF(block.kind());out.writeInt(block.properties().size());
            for(var e:new TreeMap<>(block.properties()).entrySet()){out.writeUTF(e.getKey());out.writeUTF(e.getValue());}
        }
    }
    private static Map<BlockPosition,BlockExtraction.Block> readBlocks(DataInputStream in,int minimum) throws IOException {
        int count=in.readInt();if(count<minimum || count>MAX_CELLS)throw new IOException("invalid natural genesis preimage count");
        var blocks=new LinkedHashMap<BlockPosition,BlockExtraction.Block>();
        for(int i=0;i<count;i++) {
            var p=new BlockPosition(in.readInt(),in.readInt(),in.readInt());String kind=in.readUTF();int properties=in.readInt();
            if(properties<0 || properties>64)throw new IOException("invalid natural block property count");
            var values=new TreeMap<String,String>();for(int j=0;j<properties;j++)if(values.put(in.readUTF(),in.readUTF())!=null)throw new IOException("duplicate native block property");
            if(blocks.put(p,new BlockExtraction.Block(kind,values))!=null)throw new IOException("duplicate native preimage");
        }
        return Map.copyOf(blocks);
    }
    static Manifest decode(byte[] bytes) throws IOException {
        if(bytes.length<32 || !MessageDigest.isEqual(Arrays.copyOfRange(bytes,bytes.length-32,bytes.length),
                HexFormat.of().parseHex(sha256(Arrays.copyOf(bytes,bytes.length-32)))))throw new IOException("natural genesis checksum mismatch");
        try(var in=new DataInputStream(new ByteArrayInputStream(bytes,0,bytes.length-32))) {
            int format=in.readInt();if(format!=FORMAT && format!=WITHOUT_WORKS)throw new IOException("unsupported natural genesis format");
            int size=in.readInt();if(size<1 || size>MAX_BYTES || size>in.available())throw new IOException("invalid natural genesis state length");
            var state=FrontierGenesisCodec.decode(in.readNBytes(size));
            var before=readBlocks(in,1);
            var works=format==WITHOUT_WORKS?Map.<BlockPosition,BlockExtraction.Block>of():readBlocks(in,0);
            if(in.available()!=0)throw new IOException("trailing natural genesis data");
            return new Manifest(state.bootstrap(),state.forest(),before,works);
        }
    }
    private static byte[] readBounded(Path file)throws IOException {
        try(var input=Files.newInputStream(file)) {var bytes=input.readNBytes(MAX_BYTES+1);if(bytes.length>MAX_BYTES)throw new IOException("natural genesis manifest exceeds bound");return bytes;}
    }
    private static void writeAtomic(Path file,byte[] bytes)throws IOException {
        Path temporary=file.resolveSibling(file.getFileName()+".pending");
        try(var channel=FileChannel.open(temporary,StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING,StandardOpenOption.WRITE)) {
            var buffer=ByteBuffer.wrap(bytes);while(buffer.hasRemaining())channel.write(buffer);channel.force(true);
        }
        Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        try(var directory=FileChannel.open(file.getParent(),StandardOpenOption.READ)){directory.force(true);}
    }
    private static List<BlockPosition> ordered(Collection<BlockPosition> values) {return values.stream().sorted(Comparator.comparingInt(BlockPosition::x).thenComparingInt(BlockPosition::z).thenComparingInt(BlockPosition::y)).toList();}
    private static BlockPos position(BlockPosition p){return new BlockPos(p.x(),p.y(),p.z());}
    private static String sha256(byte[] bytes) {try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
    private FrontierV3NaturalGenesis() { }
}
