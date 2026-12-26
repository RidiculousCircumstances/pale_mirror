package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind;
import java.util.*;

/** Explicit first-cut rain-fed crop policy over observed surface climate. No biome-name classification. */
public record RainfedAgronomyRules(int minimumTemperatureMilli,int optimalTemperatureMilli,int maximumTemperatureMilli,
        int minimumDownfallMilli,int optimalDownfallMilli,int slowGrowthPeriods,Map<ResourceSiteKind,Integer> yields) {
    public RainfedAgronomyRules {
        yields=Map.copyOf(yields);
        if(minimumTemperatureMilli< -2000 || maximumTemperatureMilli>4000
                || minimumTemperatureMilli>=optimalTemperatureMilli || optimalTemperatureMilli>=maximumTemperatureMilli
                || minimumDownfallMilli<0 || minimumDownfallMilli>=optimalDownfallMilli || optimalDownfallMilli>1000
                || slowGrowthPeriods<1 || slowGrowthPeriods>32 || yields.isEmpty() || yields.size()>32
                || yields.values().stream().anyMatch(value->value<1 || value>64))
            throw new IllegalArgumentException("invalid bounded rain-fed agronomy policy");
    }
    /** The climate limits of every natural world. The search for settlement places asks these too, so that
     * a place is never offered for its fields where the crop rules will refuse to sow. */
    public static RainfedAgronomyRules natural(Map<ResourceSiteKind,Integer> yields) {
        return new RainfedAgronomyRules(200,650,1800,150,600,3,yields);
    }
    public boolean suitable(SurfaceClimate climate) {
        return !climate.frostAtSurface() && climate.precipitation()
                && climate.baseTemperatureMilli()>=minimumTemperatureMilli && climate.baseTemperatureMilli()<=maximumTemperatureMilli
                && climate.downfallMilli()>=minimumDownfallMilli;
    }
    public int growthPeriods(SurfaceClimate climate) {
        if(!suitable(climate))throw new IllegalArgumentException("crop climate is unsuitable or unsupported");
        long rain=Math.max(0,optimalDownfallMilli-climate.downfallMilli());
        long cold=Math.max(0,optimalTemperatureMilli-climate.baseTemperatureMilli());
        return 1+(int)Math.max(Math.ceilDiv(rain*(slowGrowthPeriods-1),optimalDownfallMilli-minimumDownfallMilli),
                Math.ceilDiv(cold*(slowGrowthPeriods-1),optimalTemperatureMilli-minimumTemperatureMilli));
    }
    public int yield(ResourceSiteKind crop) {return Objects.requireNonNull(yields.get(crop),"crop lacks a declared rain-fed yield");}
    public String canonicalText() {
        return minimumTemperatureMilli+":"+optimalTemperatureMilli+":"+maximumTemperatureMilli+":"+minimumDownfallMilli
                +":"+optimalDownfallMilli+":"+slowGrowthPeriods+":"+yields.entrySet().stream()
                .sorted(Comparator.comparingInt(e->e.getKey().wireTag())).map(e->e.getKey().wireTag()+"="+e.getValue()).toList();
    }
}
