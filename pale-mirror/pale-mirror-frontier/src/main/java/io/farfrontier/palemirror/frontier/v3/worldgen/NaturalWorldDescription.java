package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingStyleId;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Packaged placement data; the resolved ruleset digest pins it for genesis and recovery. */
public record NaturalWorldDescription(FrontierWorldLayout layout, WorldGenesisSpec genesis) {
    public static NaturalWorldDescription installed(String name) {
        if (!name.matches("[a-z0-9-]+")) throw new IllegalArgumentException("invalid natural world description name");
        try (var input = NaturalWorldDescription.class.getResourceAsStream(
                "/io/farfrontier/palemirror/frontier/v3/worldgen/" + name + ".properties")) {
            if (input == null) throw new IllegalArgumentException("missing natural world description: " + name);
            return decode(input.readNBytes(262_145));
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    public static NaturalWorldDescription decode(byte[] bytes) {
        if (bytes.length > 262_144) throw new IllegalArgumentException("natural world description exceeds bound");
        var properties = new Properties() {
            @Override public synchronized Object put(Object key,Object value) {
                if (containsKey(key)) throw new IllegalArgumentException("duplicate world description property: " + key);
                return super.put(key,value);
            }
        };
        try { properties.load(new InputStreamReader(new ByteArrayInputStream(bytes),StandardCharsets.UTF_8)); }
        catch (IOException impossible) { throw new UncheckedIOException(impossible); }
        var values = new HashMap<String,String>(); properties.forEach((k,v)->values.put((String)k,(String)v));
        var reader = new Reader(values);
        if (reader.integer("format") != 1) throw new IllegalArgumentException("unsupported natural world description");
        long seed = Long.parseLong(reader.take("seed")); int[] bounds = reader.numbers("bounds",4);
        var world = new WorldBounds(bounds[0],bounds[1],bounds[2],bounds[3]);
        int count = reader.integer("settlements");
        if (count < 1 || count > SimulationCapacity.MAX_SETTLEMENTS) throw new IllegalArgumentException("invalid settlement count");
        var positions = new ArrayList<BlockPosition>(); var names = new ArrayList<String>(); var styles = new HashMap<SubjectId,BuildingStyleId>();
        for (int index=0;index<count;index++) {
            String prefix="settlement."+(index+1)+"."; int[] point=reader.numbers(prefix+"position",2);
            positions.add(new BlockPosition(point[0],0,point[1])); names.add(reader.take(prefix+"name"));
            styles.put(new SubjectId("settlement:"+(index+1)),new BuildingStyleId(reader.take(prefix+"style")));
        }
        var links = new ArrayList<NaturalSettlementNetwork.Link>();
        String connections=reader.take("connections");
        if (!connections.isBlank()) for (var entry:connections.split(",",-1)) {
            var ends=entry.trim().split("-",-1);
            if (ends.length!=2) throw new IllegalArgumentException("invalid natural connection");
            links.add(new NaturalSettlementNetwork.Link(Integer.parseInt(ends[0])-1,Integer.parseInt(ends[1])-1));
        }
        links=new ArrayList<>(NaturalSettlementNetwork.validate(count,links));
        var hives=new ArrayList<BlockPosition>();
        for (int i=1;i<=2;i++) { int[] point=reader.numbers("hive."+i,2);hives.add(new BlockPosition(point[0],0,point[1])); }
        var policy=new WorldGenesisSpec.NaturalPreparation(seed,reader.integer("survey.radius"),reader.integer("survey.hiveRadius"),
                reader.integer("survey.corridorHalfWidth"),reader.integer("survey.maximumChunks"),reader.integer("survey.depth"),
                reader.integer("survey.landParcelChunks"),InitialSitePreparation.VANILLA_VEGETATION_V2,links);
        var genesis=new WorldGenesisSpec(WorldGenesisSpec.Provider.NATURAL_NOISE,WorldGenesisSpec.Worksites.ECONOMIC_DEVELOPMENT,
                hives,Optional.of(policy),reader.integer("streetExtent"),
                values.containsKey("foundingResidents") ? OptionalInt.of(reader.integer("foundingResidents")) : OptionalInt.empty());
        if (!values.isEmpty()) throw new IllegalArgumentException("unknown natural world properties: "+new TreeSet<>(values.keySet()));
        var layout=new FrontierWorldLayout(world,positions,names,FrontierWorldLayout.Roads.LOCAL_ACCESS,Optional.of(Set.of()),
                FrontierWorldLayout.Terrain.FLAT,FrontierWorldLayout.ProductionSites.ADJACENT,styles);
        // Reject impossible selections before requesting even one native chunk.
        NaturalPreparationAreas.compile(world,positions,hives,policy);
        return new NaturalWorldDescription(layout,genesis);
    }
    private record Reader(Map<String,String> values) {
        String take(String key) {
            String value=values.remove(key);
            if (value==null) throw new IllegalArgumentException("missing natural world property: "+key);
            return value.trim();
        }
        int integer(String key) { return Integer.parseInt(take(key)); }
        int[] numbers(String key,int count) {
            var parts=take(key).split(",",-1);
            if (parts.length!=count) throw new IllegalArgumentException("invalid natural world coordinates: "+key);
            return Arrays.stream(parts).map(String::trim).mapToInt(Integer::parseInt).toArray();
        }
    }
}
