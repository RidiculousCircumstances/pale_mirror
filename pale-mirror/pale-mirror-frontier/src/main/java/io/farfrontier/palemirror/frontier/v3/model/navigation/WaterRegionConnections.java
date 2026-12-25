package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;
import java.util.function.*;

/** One component's directed water links. Gathering real shore contacts and
 * discovering links both retain their cursor across the shared CPU slices. */
final class WaterRegionConnections {
    private PedestrianRouteGeometry geometry;
    private final UnitNavigationProfile profile;
    private final PedestrianRegion region;
    private final int component;
    private final boolean reverse;
    private final Consumer<BlockPosition> observed;
    private final List<NavigationContact> shores=new ArrayList<>();
    private final Set<BlockPosition> missing=new LinkedHashSet<>();
    private int index;
    private WaterCrossingSearch search;
    private boolean complete;
    private long work;
    record Step(Optional<WaterCrossing> crossing,boolean complete,Set<BlockPosition> missing,long work,boolean limited) { }
    WaterRegionConnections(PedestrianRouteGeometry geometry,UnitNavigationProfile profile,
            PedestrianRegion region,int component,boolean reverse,Consumer<BlockPosition> observed) {
        this.geometry=geometry;this.profile=profile;this.region=region;this.component=component;this.reverse=reverse;this.observed=observed;
    }
    Step advance(int budget,BooleanSupplier mayContinue) {
        long before=work,limit=work+budget;
        while(!complete&&work<limit&&mayContinue.getAsBoolean()) {
            if(search==null) {
                work++;
                if(index<region.size()) {
                    int at=index++;if(region.componentAt(at)!=component)continue;
                    var support=region.surface(at);
                    // Cheap positive-water neighbour prefilter. No broad water
                    // search or clearance work for ordinary inland contacts.
                    boolean wet=false;
                    NavigationCollisionView source=next->{observed.accept(next);return geometry.collisions().orElseThrow().cell(next);};
                    for(int d=0;d<4;d++)for(int y=support.y()-1;y<=support.y()+1;y++) {
                        var next=new BlockPosition(support.x()+(d==0?1:d==2?-1:0),y,support.z()+(d==1?1:d==3?-1:0));
                        var cell=source.cell(next);
                        if(cell.isEmpty()||!cell.orElseThrow().dry()&&cell.orElseThrow().observedState().isEmpty()) {
                            if(missing.size()<512)missing.add(next);
                        }
                        if(cell.flatMap(NavigationCell::observedState).filter(s->s.kind().equals("minecraft:water")
                                &&s.properties().getOrDefault("level","").equals("0")).isPresent())wet=true;
                    }
                    if(wet)shores.addAll(NavigationBodyGeometry.travelContacts(source,support,profile,
                            (x,y,z)->NavigationBodyGeometry.clearance(source,profile,x,y,z)));
                    continue;
                }
                if(shores.isEmpty()){complete=true;break;}
                search=WaterCrossingSearch.connections(geometry,profile,shores,
                        contact->!PedestrianRegion.Tile.at(contact.support()).equals(region.tile)
                                ||region.component(contact.support())!=component,reverse,observed);
                continue;
            }
            var result=search.advance(Math.toIntExact(limit-work),mayContinue);
            work+=result.work()-searchWork;searchWork=result.work();
            if(result.crossing().isPresent())return new Step(result.crossing(),false,Set.of(),work-before,false);
            if(result.status()!=WaterCrossingSearch.Status.PLANNING) {
                complete=true;
                for(var point:result.missing())if(missing.size()<512)missing.add(point);
                return new Step(Optional.empty(),true,Set.copyOf(missing),work-before,result.status()==WaterCrossingSearch.Status.CAPACITY_LIMIT);
            }
        }
        return new Step(Optional.empty(),complete,complete?Set.copyOf(missing):Set.of(),work-before,false);
    }
    private long searchWork;
    void rebase(PedestrianRouteGeometry current){geometry=current;if(search!=null)search.rebase(current);}
    long retainedBytes(){return shores.size()*64L+(search==null?0:search.retainedBytes());}
}
