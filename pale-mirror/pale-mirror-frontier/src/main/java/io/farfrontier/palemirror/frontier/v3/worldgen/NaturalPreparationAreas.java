package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.util.*;

/** Finite geography to generate/survey at genesis. A corridor is knowledge, not a road or trade order. */
public final class NaturalPreparationAreas {
    /** Exact town patch, used for early physical preflight before generating distant geography. */
    public static List<Region> settlementPatch(WorldBounds bounds,BlockPosition town,WorldGenesisSpec.NaturalPreparation policy) {
        var regions=new HashSet<Region>();
        addArea(bounds,regions,town.x(),town.z(),policy.settlementSurveyRadius(),policy.maximumChunks());
        return ordered(regions);
    }
    public static List<Region> compile(WorldBounds bounds,List<BlockPosition> settlements,List<BlockPosition> hives,
                                       WorldGenesisSpec.NaturalPreparation policy) {
        Objects.requireNonNull(bounds);Objects.requireNonNull(policy);
        if(hives.size()!=2)throw new IllegalArgumentException("natural preparation requires two declared hive anchors");
        var links=policy.connections(settlements.size());
        var regions=new HashSet<Region>();
        for(var town:settlements)regions.addAll(settlementPatch(bounds,town,policy));
        if(regions.size()>policy.maximumChunks())throw new IllegalArgumentException("natural preparation chunk budget exhausted");
        for(var hive:hives)addArea(bounds,regions,hive.x(),hive.z(),policy.hiveSurveyRadius(),policy.maximumChunks());
        for(var link:links) addCorridor(bounds,regions,settlements.get(link.from()),settlements.get(link.to()),policy);
        return ordered(regions);
    }
    private static void addCorridor(WorldBounds bounds,Set<Region> regions,BlockPosition from,BlockPosition to,
            WorldGenesisSpec.NaturalPreparation policy) {
        int x=from.x()>>4,z=from.z()>>4,targetX=to.x()>>4,targetZ=to.z()>>4;
        long dx=Math.abs((long)targetX-x),dz=Math.abs((long)targetZ-z);
        if(Math.max(dx,dz)>SurveyedTerrain.MAX_TILES)throw new IllegalArgumentException("natural corridor exceeds preparation safety bound");
        int sx=Integer.compare(targetX,x),sz=Integer.compare(targetZ,z);long error=dx-dz;
        while(true) {
            addArea(bounds,regions,Math.addExact(Math.multiplyExact(x,16),8),Math.addExact(Math.multiplyExact(z,16),8),
                    policy.routeCorridorHalfWidth(),policy.maximumChunks());
            if(x==targetX && z==targetZ)break;
            long twice=2*error;if(twice > -dz){error-=dz;x+=sx;}if(twice < dx){error+=dx;z+=sz;}
        }
    }
    private static List<Region> ordered(Set<Region> regions) {
        return regions.stream().sorted(Comparator.comparingInt(Region::x).thenComparingInt(Region::z)).toList();
    }
    private static void addArea(WorldBounds bounds,Set<Region> regions,int x,int z,int radius,int maximum) {
        int minX=Math.subtractExact(x,radius)>>4,maxX=Math.addExact(x,radius)>>4;
        int minZ=Math.subtractExact(z,radius)>>4,maxZ=Math.addExact(z,radius)>>4;
        for(int cx=minX;cx<=maxX;cx++)for(int cz=minZ;cz<=maxZ;cz++) {
            var first=new BlockPosition(Math.multiplyExact(cx,16),0,Math.multiplyExact(cz,16));
            if(!bounds.contains(first) || !bounds.contains(first.offset(15,0,15)))
                throw new IllegalArgumentException("natural preparation escapes declared world bounds");
            regions.add(new Region(cx,cz));
            if(regions.size()>maximum)throw new IllegalArgumentException("natural preparation chunk budget exhausted");
        }
    }
    private NaturalPreparationAreas() { }
}
