package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.util.*;

/** Complete producer declaration required before captured geometry can become world knowledge. */
public record WorldTerrainSurvey(Producer producer, WorldId worldId, long seed,
                                String generationSha256, SurveyedTerrain data) {
    public enum Producer {
        NATIVE_GENERATOR(1),
        /** The generated land with the declared earthworks of its towns. */
        PREPARED_FOR_TOWNS(2);
        private final int tag;
        Producer(int tag) { this.tag=tag; }
        public int wireTag() { return tag; }
        public static Producer requireWireTag(int tag) {
            for(var value:values())if(value.tag==tag)return value;
            throw new IllegalArgumentException("unknown terrain survey producer");
        }
    }
    public WorldTerrainSurvey {
        Objects.requireNonNull(producer);Objects.requireNonNull(worldId);Objects.requireNonNull(generationSha256);Objects.requireNonNull(data);
        if(!generationSha256.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("missing exact terrain generation fingerprint");
    }
    public void requireWorld(WorldId world,long actualSeed) {
        if(!worldId.equals(world) || seed!=actualSeed)throw new IllegalArgumentException("terrain survey belongs to a different world/seed");
    }
    public WorldTerrainSurvey prepared(SurveyedTerrain worked) {
        return new WorldTerrainSurvey(Producer.PREPARED_FOR_TOWNS,worldId,seed,generationSha256,worked);
    }
    public OptionalInt groundAt(int x,int z) { return data.groundAt(x,z); }
    public Optional<NavigationCell> cellAt(BlockPosition position) { return data.cellAt(position); }
    public Optional<SurfaceClimate> climateAt(SurfaceAnchor ground) { return data.climateAt(ground); }
    public List<BlockPosition> supportCandidates(int x,int z) { return data.supportCandidates(x,z); }
    public Map<Region,SurveyedTerrain.Tile> tiles() { return data.tiles(); }
    public Set<NavigationBlockState> states() { return data.states(); }
    public String canonicalText() {
        return producer.wireTag()+":"+worldId.value().length()+":"+worldId.value()+":"+seed+":"+generationSha256+":"+data.sha256();
    }
}
