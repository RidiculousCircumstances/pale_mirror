package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Generator-only estimate. No observed terrain, world bootstrap or placement permission is produced. */
public final class NaturalLayoutForecast {
    public static final int MAX_SAMPLES=4225;
    public record Grid(NaturalTerrainSearch.Point minimum,int step,int side,List<Integer> firstAir,int seaLevel) {
        public Grid {
            Objects.requireNonNull(minimum);firstAir=List.copyOf(firstAir);
            if(step<1 || step>32 || side<2 || (long)side*side>MAX_SAMPLES
                    || firstAir.size()!=side*side || seaLevel < -2048 || seaLevel > 2048
                    || firstAir.stream().anyMatch(y->y < -2048 || y > 2048))
                throw new IllegalArgumentException("invalid bounded forecast grid");
            Math.addExact(minimum.x(),Math.multiplyExact(side-1,step));
            Math.addExact(minimum.z(),Math.multiplyExact(side-1,step));
        }
        /** Bilinear first-air interpolation, rounded to the nearest support block. Coverage gaps stay unknown; wet ground retains its support with unsafe water above. */
        public OptionalInt supportY(int x,int z) {
            long dx=(long)x-minimum.x(),dz=(long)z-minimum.z();int extent=(side-1)*step;
            if(dx<0 || dz<0 || dx>extent || dz>extent)return OptionalInt.empty();
            int ix=Math.min((int)dx/step,side-2),iz=Math.min((int)dz/step,side-2);
            double tx=(dx-(long)ix*step)/(double)step,tz=(dz-(long)iz*step)/(double)step;
            int a=ix*side+iz,b=(ix+1)*side+iz,c=a+1,d=b+1;
            double y=(1-tx)*((1-tz)*firstAir.get(a)+tz*firstAir.get(c))
                    +tx*((1-tz)*firstAir.get(b)+tz*firstAir.get(d));
            return OptionalInt.of((int)Math.round(y)-1);
        }
        public BuildingSiteSurvey estimatedSurvey() { return estimatedSurvey(()->false); }
        public BuildingSiteSurvey estimatedSurvey(BooleanSupplier cancelled) {
            Objects.requireNonNull(cancelled);
            return new BuildingSiteSurvey() {
                private void check(){if(cancelled.getAsBoolean())throw new java.util.concurrent.CancellationException("layout forecast cancelled");}
                public Optional<SurfaceAnchor> groundAt(int x,int z) {
                    check();var y=supportY(x,z);return y.isEmpty()?Optional.empty():Optional.of(SurfaceAnchor.at(x,y.getAsInt(),z));
                }
                public Optional<NavigationCell> cellAt(BlockPosition p) {
                    check();var y=supportY(p.x(),p.z());return y.isEmpty()?Optional.empty()
                            :Optional.of(p.y()<=y.getAsInt()?NavigationCell.SOLID:p.y()<seaLevel
                                    ?new NavigationCell(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape.EMPTY,false):NavigationCell.AIR);
                }
            };
        }
    }
    public enum Outcome { FIT_ESTIMATE, NO_FIT_ESTIMATE }
    public record Building(SubjectId id,BuildingPlanRef content,FacilityFacing facing,BlockPosition anchor,
                           BuildingVolume parcel,int removedBlocks,int placedBlocks) { }
    public record Report(String evidence,boolean placementAuthority,String assumptions,Outcome outcome,
                         String rulesetSha256,int settlement,int residents,int requestedBuildings,Grid grid,
                         List<Building> buildings,Optional<SettlementLayout> layout,Optional<String> reason) {
        public Report { buildings=List.copyOf(buildings); }
    }
    public static Grid sample(NaturalTerrainSearch.Point center,int radius,int step,NaturalTerrainSearch.Source source,BooleanSupplier cancelled) {
        Objects.requireNonNull(source);Objects.requireNonNull(cancelled);
        if(radius<16 || radius>512 || step<1 || step>32 || radius%step!=0
                || (long)(2*(radius/step)+1)*(2*(radius/step)+1)>MAX_SAMPLES)
            throw new IllegalArgumentException("forecast grid exceeds sample budget");
        var minimum=new NaturalTerrainSearch.Point(Math.subtractExact(center.x(),radius),Math.subtractExact(center.z(),radius));
        int side=2*(radius/step)+1;
        Math.addExact(minimum.x(),Math.multiplyExact(side-1,step));Math.addExact(minimum.z(),Math.multiplyExact(side-1,step));
        var heights=new ArrayList<Integer>();
        for(int x=0;x<side;x++)for(int z=0;z<side;z++) {
            if(cancelled.getAsBoolean())throw new java.util.concurrent.CancellationException("layout forecast cancelled");
            int wx=minimum.x()+x*step,wz=minimum.z()+z*step;
            heights.add(source.firstAir(wx,wz));
        }
        return new Grid(minimum,step,side,heights,source.seaLevel());
    }
    public static Report evaluate(long seed,int index,FrontierRuleset rules,Grid grid) {
        return evaluate(seed,index,rules,grid,()->false);
    }
    public static Report evaluate(long seed,int index,FrontierRuleset rules,Grid grid,BooleanSupplier cancelled) {
        var id=new SubjectId("settlement:"+(index+1));var style=rules.worldLayout().settlementStyles().getOrDefault(id,SettlementLayoutRules.standard().styleFor(id));
        var program=FrontierBootstrapper.settlementProgram(seed,index,rules,style);
        var source=grid.estimatedSurvey(cancelled);var buildings=new ArrayList<Building>();
        Optional<SettlementLayout> layout=Optional.empty();Optional<String> reason=Optional.empty();
        try {
            var plan=SettlementLayoutPlanner.forecast(seed,id,style,rules.worldLayout().settlements().get(index),source,
                    rules.worldLayout().bounds(),program.requests(),rules.genesis().streetExtent(),
                    IndependentSettlementProfiles.declarationHome(rules,id));
            for(var b:plan.buildings()) {
                var site=BuildingSitePlan.compile(source,b);
                buildings.add(new Building(b.id(),b.building(),b.facing(),b.anchor(),b.placement().volume(b.definition().parcel()),site.removedBlocks(),site.placedBlocks()));
            }
            layout=Optional.of(plan.layout());
        } catch(IllegalArgumentException unsuitable) {reason=Optional.ofNullable(unsuitable.getMessage());}
        return new Report("INTERPOLATED_GENERATOR_HEIGHTS_BEFORE_FEATURES",false,
                "Solid ground below interpolated heights; water up to sea level, clear air above. Trees, caves, features and sub-grid relief are unknown. Both outcomes require native admission.",
                layout.isPresent()?Outcome.FIT_ESTIMATE:Outcome.NO_FIT_ESTIMATE,rules.contentSha256(),index+1,program.residents(),program.requests().size(),grid,buildings,layout,reason);
    }
    private NaturalLayoutForecast() { }
}
