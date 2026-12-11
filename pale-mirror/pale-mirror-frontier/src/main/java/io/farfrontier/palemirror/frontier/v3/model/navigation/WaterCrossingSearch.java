package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Consumer;
import org.jgrapht.graph.*;
import org.jgrapht.traverse.ClosestFirstIterator;

/** Incremental, directed discovery of one continuous still-water crossing.
 * Uses immutable captured facts; no world access, loading or movement authority. */
public final class WaterCrossingSearch {
    /** Recheck the retained physical section without searching for another
     * path or declaring its old geometry current merely because it was saved. */
    public static Validation validate(PedestrianRouteGeometry geometry,WaterCrossing crossing){return new Validation(geometry,crossing);}
    public static PathValidation validatePath(PedestrianRouteGeometry geometry,WaterCrossing crossing,
            TravelCorridor path,NavigationContact target){return new PathValidation(geometry,crossing,path,target);}
    /** A retained remainder or return path. Includes actual-pose connectors;
     * the unused, possibly destroyed far shore is not a condition of retreat. */
    public static final class PathValidation {
        private final WaterCrossing crossing;
        private final WaterCrossingSearch check;
        private final TravelCorridor path;
        private final NavigationContact target;
        private int index=-1;
        private long work;
        private Result result;
        private PathValidation(PedestrianRouteGeometry geometry,WaterCrossing crossing,TravelCorridor path,NavigationContact target){
            this.crossing=crossing;this.path=path;this.target=target;
            if(!path.points().getLast().equals(WaterCrossing.shorePose(target))
                    ||!target.equals(crossing.entry())&&!target.equals(crossing.exit()))throw new IllegalArgumentException("water continuation lost its shore");
            check=new WaterCrossingSearch(geometry,crossing.profile(),crossing.entry(),crossing.exit());
        }
        public Result advance(int budget,BooleanSupplier mayContinue){
            if(result!=null)return result;
            for(int n=0;n<budget&&mayContinue.getAsBoolean();n++){
                work++;boolean valid;
                if(index<0){index=0;valid=check.shoreAllowed(target);}
                else if(index<path.points().size()){
                    var at=path.points().get(index);
                    var before=index==0?at:path.points().get(index-1);
                    valid=check.sweep(before,at);
                    // Retained section edges are at most one column. A native
                    // impulse connector may be longer, so inspect each crossed column.
                    int samples=Math.max(1,(int)Math.ceil(Math.max(Math.abs(at.x()-before.x()),Math.abs(at.z()-before.z()))*2));
                    for(int sample=0;valid&&sample<=samples;sample++){
                        double f=(double)sample/samples;
                        int x=(int)Math.floor(before.x()+(at.x()-before.x())*f),z=(int)Math.floor(before.z()+(at.z()-before.z())*f);
                        var column=new BlockPosition(x,crossing.water().getFirst().y(),z);
                        if(check.still(column))valid=check.pose(new Node(x,column.y(),z,0,0));
                        else valid=check.view.cell(column).filter(NavigationCell::dry).isPresent();
                    }
                    index++;
                }else return result=new Result(Status.FOUND,Optional.of(crossing),Set.of(),work);
                if(!valid)return result=new Result(check.missing.isEmpty()?Status.NO_SUPPORTED_CROSSING:Status.UNKNOWN_GEOMETRY,Optional.empty(),Set.copyOf(check.missing),work);
            }
            return new Result(Status.PLANNING,Optional.empty(),Set.of(),work);
        }
    }
    public static final class Validation {
        private final WaterCrossing crossing;
        private final WaterCrossingSearch check;
        private int phase,index;private long work;private Result result;
        private Validation(PedestrianRouteGeometry geometry,WaterCrossing crossing){
            this.crossing=crossing;check=new WaterCrossingSearch(geometry,crossing.profile(),crossing.entry(),crossing.exit());
        }
        public Result advance(int budget,BooleanSupplier mayContinue){
            if(result!=null)return result;
            for(int n=0;n<budget&&mayContinue.getAsBoolean();n++){
                work++;boolean valid;
                if(phase==0){phase++;valid=check.shoreAllowed(crossing.entry())&&check.shoreAllowed(crossing.exit());}
                else if(index<crossing.water().size()){
                    var at=crossing.water().get(index);valid=check.pose(new Node(at.x(),at.y(),at.z(),0,0));
                    if(valid&&index>0)valid=check.sweep(WaterCrossing.waterPose(crossing.water().get(index-1),crossing.profile()),WaterCrossing.waterPose(at,crossing.profile()));
                    index++;
                }else{
                    valid=check.shoreJoin(WaterCrossing.waterPose(crossing.water().getFirst(),crossing.profile()),crossing.entry(),true)
                            &&check.shoreJoin(WaterCrossing.waterPose(crossing.water().getLast(),crossing.profile()),crossing.exit(),false);
                    if(valid)return result=new Result(Status.FOUND,Optional.of(crossing),Set.of(),work);
                }
                if(!valid)return result=new Result(check.missing.isEmpty()?Status.NO_SUPPORTED_CROSSING:Status.UNKNOWN_GEOMETRY,Optional.empty(),Set.copyOf(check.missing),work);
            }
            return new Result(Status.PLANNING,Optional.empty(),Set.of(),work);
        }
    }
    public enum Status { PLANNING, FOUND, NO_SUPPORTED_CROSSING, UNKNOWN_GEOMETRY, CAPACITY_LIMIT }
    private static final int MAX_WATER_NODES=32_768,MAX_COLUMN_FACTS=65_536;
    public record Result(Status status,Optional<WaterCrossing> crossing,Set<BlockPosition> missing,long work) { }
    private record Node(int x,int y,int z,int shore,double feetY) {
        BlockPosition block(){return new BlockPosition(x,y,z);}
    }
    private PedestrianRouteGeometry geometry;
    private Optional<PedestrianGeometryExport> policy;
    private final UnitNavigationProfile profile;
    private final NavigationContact entry,exit;
    private final List<NavigationContact> origins;
    private final List<Node> roots=new ArrayList<>();
    private int nextRoot;
    private final Predicate<NavigationContact> acceptsExit;
    private final Consumer<BlockPosition> observed;
    private final boolean reverse, enumerate;
    private final Map<Node,NavigationContact> shores=new LinkedHashMap<>();
    private final NavigationCollisionView view;
    private final NavigationCollisionView bodyView;
    private final Set<BlockPosition> missing=new LinkedHashSet<>();
    private final Map<Node,Boolean> poses=new HashMap<>();
    private final Set<Node> expanded=new HashSet<>();
    private final DefaultDirectedWeightedGraph<Node,DefaultWeightedEdge> graph=new DefaultDirectedWeightedGraph<>(DefaultWeightedEdge.class);
    private final Node start;
    private Node end;
    private ClosestFirstIterator<Node,DefaultWeightedEdge> search;
    private Node rewind;
    private final ArrayList<BlockPosition> reversed=new ArrayList<>();
    private boolean initialized;
    private long work;
    private Result terminal;
    public WaterCrossingSearch(PedestrianRouteGeometry geometry,UnitNavigationProfile profile,
            NavigationContact entry,NavigationContact exit) {
        this(geometry,profile,List.of(entry),Objects.requireNonNull(exit),exit::equals,false,false,at->{});
    }
    /** Enumerate directed links from one real shore to other accepted shores.
     * A returned crossing is consumed by the next advance; exhaustion is terminal.
     * The caller owns graph-component membership, not this physical search. */
    public static WaterCrossingSearch connections(PedestrianRouteGeometry geometry,UnitNavigationProfile profile,
            NavigationContact shore,Predicate<NavigationContact> acceptsExit,boolean reverse,Consumer<BlockPosition> observed) {
        return connections(geometry,profile,List.of(shore),acceptsExit,reverse,observed);
    }
    public static WaterCrossingSearch connections(PedestrianRouteGeometry geometry,UnitNavigationProfile profile,
            List<NavigationContact> shores,Predicate<NavigationContact> acceptsExit,boolean reverse,Consumer<BlockPosition> observed) {
        return new WaterCrossingSearch(geometry,profile,shores,null,acceptsExit,reverse,true,observed);
    }
    private WaterCrossingSearch(PedestrianRouteGeometry geometry,UnitNavigationProfile profile,
            List<NavigationContact> origins,NavigationContact exit,Predicate<NavigationContact> acceptsExit,
            boolean reverse,boolean enumerate,Consumer<BlockPosition> observed) {
        this.geometry=Objects.requireNonNull(geometry);this.profile=Objects.requireNonNull(profile);
        this.origins=List.copyOf(origins);
        if(this.origins.isEmpty())throw new IllegalArgumentException("water discovery needs an actual shore");
        this.entry=this.origins.getFirst();this.exit=exit;
        this.acceptsExit=Objects.requireNonNull(acceptsExit);this.reverse=reverse;this.enumerate=enumerate;
        this.observed=Objects.requireNonNull(observed);
        view=at->{
            this.observed.accept(at);
            var cell=this.geometry.collisions().flatMap(v->v.cell(at));
            if(cell.isEmpty())remember(at);
            else if(!cell.orElseThrow().dry()&&cell.orElseThrow().observedState().isEmpty())remember(at);
            return cell;
        };
        // Shore contact restrictions are not solid volumes: known AIR and water
        // are normally excluded as supports. Apply those at shoreAllowed only;
        // the interior consumes actual collision boxes and occupied volumes.
        // A legacy provider without this policy seam cannot authorize swimming.
        policy=geometry.nativeInput();
        bodyView=at->{
            var cell=view.cell(at);
            if(cell.isEmpty())return cell;
            if(policy.isEmpty())return Optional.empty();
            return policy.orElseThrow().occupied(at)
                    ?Optional.of(NavigationCell.SOLID):cell;
        };
        start=node(entry,1);
        if(exit!=null){end=node(exit,2);graph.addVertex(end);shores.put(end,exit);}
    }
    private static Node node(NavigationContact contact,int shore) {
        var p=contact.support();return new Node(p.x(),p.y(),p.z(),shore,contact.feetY());
    }
    /** Caller has validated every already consulted regional dependency. */
    void rebase(PedestrianRouteGeometry current){geometry=current;policy=current.nativeInput();}
    public Result advance(int budget,BooleanSupplier mayContinue) {
        if(budget<1)throw new IllegalArgumentException("positive crossing allowance required");
        if(terminal!=null){
            if(!enumerate||terminal.status()!=Status.FOUND)return terminal;
            terminal=null;rewind=null;reversed.clear();end=null;
        }
        long limit=work+budget;
        while(work<limit&&mayContinue.getAsBoolean()) {
            if(graph.vertexSet().size()>MAX_WATER_NODES||poses.size()>MAX_COLUMN_FACTS)
                return terminal=new Result(Status.CAPACITY_LIMIT,Optional.empty(),Set.of(),work);
            work++;
            if(!initialized) {
                long span=exit==null?0:Math.abs((long)start.x-end.x)+Math.abs((long)start.z-end.z);
                if(span>WaterCrossing.MAX_WATER_BLOCKS+2 || exit!=null&&start.block().equals(end.block())
                        || exit!=null&&!shoreAllowed(exit))return finish();
                if(nextRoot<origins.size()) {
                    var root=origins.get(nextRoot++);
                    if(shoreAllowed(root)){var node=node(root,1);graph.addVertex(node);shores.put(node,root);roots.add(node);}
                    continue;
                }
                if(roots.isEmpty())return finish();
                var lazy=new GraphDelegator<Node,DefaultWeightedEdge>(graph){
                    @Override public Set<DefaultWeightedEdge> outgoingEdgesOf(Node from) {
                        expand(from);return super.outgoingEdgesOf(from);
                    }
                };
                search=new ClosestFirstIterator<>(lazy,roots,WaterCrossing.MAX_WATER_BLOCKS);
                initialized=true;
                search.setCrossComponentTraversal(false);continue;
            }
            if(rewind!=null) {
                if(rewind.shore==1) {
                    Collections.reverse(reversed);
                    if(reverse)Collections.reverse(reversed);
                    var other=shores.get(end);
                    var origin=shores.get(rewind);
                    var crossing=new WaterCrossing(reverse?other:origin,reverse?origin:other,profile,reversed,search.getShortestPathLength(end));
                    return terminal=new Result(Status.FOUND,Optional.of(crossing),Set.of(),work);
                }
                if(rewind.shore==0)reversed.add(rewind.block());
                var edge=search.getSpanningTreeEdge(rewind);
                if(edge==null)throw new IllegalStateException("water path lost its directed predecessor");
                rewind=graph.getEdgeSource(edge);continue;
            }
            if(!search.hasNext())return finish();
            var next=search.next();if(next.shore==2){end=next;rewind=end;}
        }
        return new Result(Status.PLANNING,Optional.empty(),Set.of(),work);
    }
    private void expand(Node from) {
        if(from.shore==2||!expanded.add(from))return;
        for(int direction=0;direction<4;direction++) {
            int x=from.x+(direction==0?1:direction==2?-1:0),z=from.z+(direction==1?1:direction==3?-1:0);
            if(!geometry.bounds().contains(new BlockPosition(x,0,z)))continue;
            if(from.shore==0) {
                var at=WaterCrossing.waterPose(from.block(),profile);
                if(exit!=null){
                    if(x==end.x&&z==end.z&&shoreJoin(at,exit,reverse))link(from,end,WaterCrossing.shoreDistance(from.block(),exit));
                }else{
                    for(var support:geometry.surfacesAt(x,z)) {
                        if(support.equals(entry.support())||geometry.supportExcluded(support)||!geometry.supportAvailable(support)||geometry.blocked(support))continue;
                        for(var contact:NavigationBodyGeometry.contacts(view,support,profile,.5,.5)) {
                            if(!acceptsExit.test(contact)||!shoreJoin(at,contact,reverse))continue;
                            var shore=node(contact,2);shores.putIfAbsent(shore,contact);
                            link(from,shore,WaterCrossing.shoreDistance(from.block(),contact));break;
                        }
                    }
                }
            }
            var origin=from.shore==1?shores.get(from):null;
            int low=from.shore==1?(int)Math.floor(origin.feetY())-2:from.y;
            int high=from.shore==1?(int)Math.floor(origin.feetY()):from.y;
            for(int y=low;y<=high;y++) {
                var to=new Node(x,y,z,0,0);
                if(exit!=null) {
                    long lowerBound=Math.abs((long)to.x-start.x)+Math.abs((long)to.z-start.z)-1
                            +Math.abs((long)to.x-end.x)+Math.abs((long)to.z-end.z);
                    if(lowerBound>WaterCrossing.MAX_WATER_BLOCKS)continue;
                }
                if(!pose(to))continue;
                var at=WaterCrossing.waterPose(to.block(),profile);
                if(from.shore==1) {
                    if(shoreJoin(at,origin,!reverse))link(from,to,WaterCrossing.shoreDistance(to.block(),origin));
                } else if(sweep(WaterCrossing.waterPose(from.block(),profile),at))link(from,to,1);
            }
        }
    }
    private boolean shoreAllowed(NavigationContact shore) {
        return geometry.bounds().contains(shore.support().support())&&!geometry.supportExcluded(shore.support())&&geometry.supportAvailable(shore.support())
                &&!geometry.blocked(shore.support())&&NavigationBodyGeometry.supports(bodyView,profile,shore);
    }
    private void link(Node a,Node b,double distance) {
        graph.addVertex(b);var edge=graph.addEdge(a,b);
        if(edge!=null)graph.setEdgeWeight(edge,distance);
    }
    private boolean pose(Node node) {
        return poses.computeIfAbsent(node,at->{
            if(!still(at.block()))return false;
            var above=view.cell(at.x,at.y+1,at.z);
            if(above.isEmpty()||!above.orElseThrow().dry())return false;
            // Conservative zero-flow proof, not "source block means still".
            // Equal neighbouring source heights contribute zero. At a dry side
            // require dry below as well: getFlow can otherwise pull toward a drop.
            for(int d=0;d<4;d++) {
                int x=at.x+(d==0?1:d==2?-1:0),z=at.z+(d==1?1:d==3?-1:0);
                var side=new BlockPosition(x,at.y,z);
                if(still(side))continue;
                var cell=view.cell(side);var below=view.cell(x,at.y-1,z);
                if(cell.isEmpty()||below.isEmpty()||!cell.orElseThrow().dry()||!below.orElseThrow().dry())return false;
            }
            var p=WaterCrossing.waterPose(at.block(),profile);
            return NavigationBodyGeometry.clearance(bodyView,profile,p.x(),p.y(),p.z(),WaterCrossingSearch::medium)==NavigationBodyGeometry.Clearance.CLEAR;
        });
    }
    private boolean still(BlockPosition at) {
        return view.cell(at).flatMap(NavigationCell::observedState).filter(s->s.kind().equals("minecraft:water")
                && s.properties().getOrDefault("level","").equals("0")).isPresent();
    }
    private static boolean medium(NavigationCell cell) {
        return cell.dry()||cell.observedState().filter(s->s.kind().equals("minecraft:water")
                && s.properties().getOrDefault("level","").equals("0")).isPresent();
    }
    private boolean shoreJoin(TravelCorridor.Point water,NavigationContact shore,boolean entering) {
        double rise=entering?water.y()-shore.feetY():shore.feetY()-water.y();
        if(rise>profile.maximumAscent()+1e-7||-rise>profile.dropBlocks()+1e-7)return false;
        var raised=new TravelCorridor.Point(water.x(),shore.feetY(),water.z());var land=WaterCrossing.shorePose(shore);
        // Cross the ledge at its height, then lower/raise inside the water
        // column; a diagonal bounding box would collide with the real bank.
        return entering?sweep(land,raised)&&sweep(raised,water):sweep(water,raised)&&sweep(raised,land);
    }
    private boolean sweep(TravelCorridor.Point a,TravelCorridor.Point b) {
        return NavigationBodyGeometry.sweep(bodyView,profile,a.x(),a.y(),a.z(),b.x(),b.y(),b.z(),WaterCrossingSearch::medium);
    }
    private void remember(BlockPosition at){if(missing.size()<512)missing.add(at);}
    private Result finish(){return terminal=new Result(missing.isEmpty()?Status.NO_SUPPORTED_CROSSING:Status.UNKNOWN_GEOMETRY,Optional.empty(),Set.copyOf(missing),work);}
    public long retainedBytes(){return 256L*(graph.vertexSet().size()+graph.edgeSet().size()+poses.size())
            +64L*(missing.size()+origins.size()+shores.size()+roots.size()+reversed.size());}
}
